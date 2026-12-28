package probe

import dotty.tools.dotc.*
import util.SourceFile
import ast.{tpd, untpd}
import ast.Trees.*
import core.*, Contexts.*, Names.*, StdNames.*, Symbols.*, Types.*, Flags.*, Phases.*, Decorators.*, Constants.*
import DenotTransformers.*, SymDenotations.*, Denotations.*
import plugins.*
import transform.{Pickler, Inlining}

class EntityProbe extends StandardPlugin:
  val name = "entityprobe"
  val description = "spike: Optimus-style entity transforms on stock dotc"
  override def initialize(options: List[String])(using Context): List[PluginPhase] =
    new AdjustAst :: new GenNodeMethods :: Nil

/** Pre-typer: what optimus_adjustast does. Adds the Entity parent and a companion with a member users can call. */
class AdjustAst extends PluginPhase:
  import untpd.*
  val phaseName = "optimus_adjustast"
  override val runsAfter = Set("parser")
  override val runsBefore = Set("typer")
  override def run(using Context): Unit =
    val unit = ctx.compilationUnit
    unit.untpdTree = Adjust.transform(unit.untpdTree)

  private def hasAnnot(md: MemberDef, n: String)(using Context) = md.mods.annotations.exists {
    case Apply(Select(New(Ident(name)), _), _) => name.toString == n
    case _ => false
  }
  private object Adjust extends UntypedTreeMap:
    override def transformStats(trees: List[Tree], owner: Symbol)(using Context): List[Tree] =
      val out = super.transformStats(trees, owner)
      val modules = out.collect { case m: ModuleDef => m.name.toString }.toSet
      out.flatMap {
        case cd @ TypeDef(cname, t: Template) if hasAnnot(cd, "entityA") =>
          given SourceFile = ctx.source
          val sp = cd.span.focus
          val entityT = Select(Select(Ident(nme.ROOTPKG), "opt".toTermName), "Entity".toTypeName).withSpan(sp)
          val base = Select(Select(Ident(nme.ROOTPKG), "opt".toTermName), "EntityCompanion".toTypeName).withSpan(sp)
          val t1 = cpy.Template(t)(parents = t.parents :+ entityT)
          val cd1 = cpy.TypeDef(cd)(rhs = t1).withMods(cd.mods)
          def optSel(n: String) = Select(Select(Ident(nme.ROOTPKG), "opt".toTermName), n.toTermName).withSpan(sp)
          val infos = t.body.collect { case dd: DefDef if hasAnnot(dd, "nodeA") =>
            val rhs =
              if dd.paramss.isEmpty then // result type of the member is left to typer: PropertyInfo0[E, R] is inferred through the lambda
                val e = ValDef("e$".toTermName, Ident(cname).withSpan(sp), EmptyTree).withSpan(sp).withFlags(Param)
                Apply(Select(optSel("PropertyInfo0"), "mk".toTermName), Function(e :: Nil, Select(Ident("e$".toTermName), dd.name)) :: Nil)
              else Apply(optSel("PropertyInfo"), Literal(Constant(dd.name.toString)))
            ValDef(dd.name, TypeTree(), rhs.withSpan(sp)).withSpan(sp)
          }
          if modules(cname.toString) then cd1 :: Nil
          else
            val companion = ModuleDef(cname.toTermName,
              Template(emptyConstructor, AppliedTypeTree(base, Ident(cname)).withSpan(sp) :: Nil, Nil, EmptyValDef, infos)).withSpan(sp)
            companion :: cd1 :: Nil
        case other => other :: Nil
      }

/** Post-pickler: what optimus_generatenodemethods does. foo -> foo$queued, invisible to typer and TASTy,
 *  but present on symbols loaded from other compilation runs too. */
class GenNodeMethods extends PluginPhase, IdentityDenotTransformer, InfoTransformer:
  self =>
  import tpd.*
  val phaseName = "optimus_generatenodemethods"
  override val runsAfter = Set("postInlining")
  override val runsBefore = Set("staging")
  override def changesMembers = true

  private def nodeAnnot(using Context) = getClassIfDefined("opt.nodeA")
  private def nodeCls(using Context) = requiredClass("opt.Node")
  private def isNode(s: Symbol)(using Context) = s.is(Method) && nodeAnnot.exists && s.hasAnnotation(nodeAnnot)

  override def transform(ref: SingleDenotation)(using Context): SingleDenotation = super[InfoTransformer].transform(ref)

  def transformInfo(tp: Type, sym: Symbol)(using Context): Type = tp match
    case ci: ClassInfo if !sym.is(JavaDefined) && !sym.is(Package) && !sym.enclosingPackageClass.fullName.toString.startsWith("scala") =>
      val nodes = ci.decls.toList.filter(isNode)
      if nodes.isEmpty then tp
      else
        val ds = ci.decls.cloneScope
        nodes.foreach { m =>
          val info = m.info match
            case mt: MethodType => mt.derivedLambdaType(resType = nodeCls.typeRef.appliedTo(mt.resType))
            case ExprType(r)    => MethodType(Nil, nodeCls.typeRef.appliedTo(r))
            case t => t
          ds.enter(newSymbol(sym, (m.name.toString + "$queued").toTermName, Method | Synthetic, info, coord = m.coord))
        }
        ci.derivedClassInfo(decls = ds)
    case _ => tp

  override def prepareForUnit(tree: Tree)(using Context): Context = ctx
  override def transformTemplate(t: Template)(using Context): Tree =
    val cls = ctx.owner.enclosingClass
    val extra = t.body.collect { case dd: DefDef if isNode(dd.symbol) =>
      atPhase(self.next) {
        val q = cls.info.decl((dd.name.toString + "$queued").toTermName).symbol.asTerm
        DefDef(q, paramss =>
          val call = if dd.symbol.info.isInstanceOf[ExprType] then This(cls.asClass).select(dd.symbol)
                     else This(cls.asClass).select(dd.symbol).appliedToArgss(paramss)
          New(nodeCls.typeRef.appliedTo(call.tpe.widen), call :: Nil)).withSpan(dd.span.focus)
      }
    }
    cpy.Template(t)(body = t.body ++ extra)

  /** `opt.await(x.foo(1))` stands in for nodelift: redirect to foo$queued, including on separately compiled classes. */
  override def transformApply(tree: Apply)(using Context): Tree = tree match
    case Apply(TypeApply(f, _), Apply(sel @ Select(q, n), args) :: Nil)
        if f.symbol.name.toString == "asNode" && isNode(sel.symbol) =>
      atPhase(self.next) {
        val q1 = q.tpe.widen.member((n.toString + "$queued").toTermName).symbol
        q.select(q1).appliedToArgs(args).withSpan(tree.span)
      }
    case _ => tree
