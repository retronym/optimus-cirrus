package probe

import dotty.tools.dotc.*
import ast.tpd
import core.*, Contexts.*, Symbols.*, Types.*, Decorators.*, Names.*, Annotations.*
import plugins.{PluginPhase, StandardPlugin}

/** What AutoAsyncComponent.scala:1886-2000 does for calls that take closures: if a closure calls a node, call the overload
 *  (or foo$NF) that takes a NodeFunction. It runs after inlining because the calls to Lambda1.create are in macro expansions. */
class AsyncVariants extends StandardPlugin:
  val name = "asyncvariants"
  val description = "spike: node variants of query methods"
  override def initialize(options: List[String])(using Context): List[PluginPhase] = new AsyncVariantsPhase :: Nil

class AsyncVariantsPhase extends PluginPhase:
  import tpd.*
  val phaseName = "optimus_autoasync"
  override val runsAfter = Set("postInlining")
  override val runsBefore = Set("staging")

  private def isAsync(s: Symbol)(using Context) = s.exists && s.is(Flags.Method) &&
    List("optimus.platform.node", "optimus.platform.async").exists(n => { val c = getClassIfDefined(n); c.exists && s.hasAnnotation(c) })

  /** @alwaysAutoAsyncArgs: only the node version has a body, so it is used for every closure. */
  private def isAlways(s: Symbol)(using Context) = s.exists && s.is(Flags.Method) &&
    { val c = getClassIfDefined("optimus.platform.annotations.alwaysAutoAsyncArgs"); c.exists && s.hasAnnotation(c) }

  private def typeArity(s: Symbol)(using Context) = s.info match { case p: PolyType => p.paramNames.size; case _ => 0 }
  // AutoAsync also makes collection and Option methods async when their closures are. This probe only reproduces the effect on the caller.
  private def isCollectionOp(s: Symbol)(using Context) = s.exists && (s.owner == defn.OptionClass || s.owner.fullName.toString.startsWith("scala.collection."))

  /** Closures and by-name arguments inside t run later, so they do not count unless a collection method runs them. */
  private def callsNode(t: Tree)(using Context): Boolean = new TreeAccumulator[Boolean]:
    def apply(b: Boolean, t: Tree)(using Context) = b || (t match
      case t: RefTree if isAsync(t.symbol) => true
      case closureDef(_) => false
      case Apply(f, args) => f.tpe.widen match
        case _: MethodType if isCollectionOp(f.symbol) && args.exists(asyncClosure) => true
        case mt: MethodType => args.zip(mt.paramInfos).foldLeft(apply(b, f)) { case (b, (a, p)) => if p.isInstanceOf[ExprType] then b else apply(b, a) }
        case _ => foldOver(b, t)
      case _ => foldOver(b, t))
  .apply(false, t)

  private def stripInlined(t: Tree): Tree = t match { case Inlined(_, Nil, e) => stripInlined(e); case Typed(e, _) => stripInlined(e); case Block(Nil, e) => stripInlined(e); case _ => t }
  private def asyncClosure(t: Tree)(using Context) = stripInlined(t) match { case closureDef(d) => callsNode(d.rhs); case _ => false }

  override def transformApply(t: Apply)(using Context): Tree = t.fun match
    case fun if t.args.exists(asyncClosure) || isAlways(fun.symbol) =>
      val (sel, targs) = fun match { case TypeApply(s, ts) => (s, ts); case s => (s, Nil) }
      sel match
        case Select(qual, n) if sel.symbol.exists && !t.tpe.widen.isInstanceOf[MethodType] =>
          val m = sel.symbol; val decls = m.owner.info.decls.toList
          def params(s: Symbol) = qual.tpe.widen.memberInfo(s).appliedTo(targs.map(_.tpe)).paramInfoss
          def nodeFunction(p: Type, c: Type) = defn.isFunctionType(p) && {
            val k = c.typeSymbol.fullName.toString
            k == s"optimus.platform.NodeFunction${p.argInfos.size - 1}" && p.argInfos.corresponds(c.argInfos)(_ =:= _) }
          decls.find(c => c != m && c.is(Flags.Method) && (c.name == m.name || c.name.toString == m.name.toString + "$NF")
            && typeArity(c) == typeArity(m) && c.info.paramNamess.map(_.size) == m.info.paramNamess.map(_.size)
            && params(m).flatten.corresponds(params(c).flatten)((p, c) => p =:= c || nodeFunction(p, c))) match
            case Some(c) =>
              val as = t.args.zip(params(m).head).zip(params(c).head).map { case ((a, p), cp) =>
                if p =:= cp then a
                else
                  val ps = p.argInfos
                  val asNode = requiredModule("optimus.platform.asNode")
                  val lift = asNode.info.member("apply".toTermName).alternatives.map(_.symbol).find(s => s.info.firstParamTypes.head.argInfos.size == ps.size).get
                  ref(asNode).select(lift).appliedToTypes(ps).appliedTo(a) }
              qual.select(c).appliedToTypeTrees(targs).appliedToArgs(as).withSpan(t.span)
            case None => report.echo(s"no node variant of ${m.showFullName}", t.srcPos); t
        case _ => t
    case _ => t
