package probe

import dotty.tools.dotc.*
import ast.tpd
import core.*, Contexts.*, Names.*, Symbols.*, Types.*, Flags.*, Decorators.*, Constants.*
import plugins.PluginPhase
import optimus.tools.scalacplugins.entity.reporter.OptimusErrors.{ERROR_LOCATION_TAG_MATCHING_METHOD, ERROR_LOCATION_TAG_MUST_BE_RT}
import optimus.tools.scalacplugins.entity.reporter.OptimusNonErrorMessages.LOCATION_TAG_INVALID_USE
import NameOps.*
import Alarms.alarm

/** Gives a @withLocationTag method the place of its call, for objects that are the same only if they come from the same place, such as a ScenarioMap.
 *  That place has to run once for each entity, so the call must be in the value of a field of an entity, outside of functions. */
class LocationTags(nodes: Nodes) extends PluginPhase:
  import tpd.*
  val phaseName = "optimus_location_tag"
  override val runsAfter = Set("postInlining")
  override val runsBefore = Set("optimus_autoasync")
  override def isEnabled(using Context) = nodes.optimus && getClassIfDefined("optimus.platform.annotations.withLocationTag").exists
  override def run(using Context): Unit = ctx.compilationUnit.tpdTree = new Tagger().transform(ctx.compilationUnit.tpdTree)

  private def tagClass(using Context) = requiredClass("optimus.platform.LocationTag")

  private class Tagger(using Context) extends TreeMap:
    private var field: Option[ValDef] = None
    private def in(f: Option[ValDef])(op: => Tree): Tree = { val saved = field; field = f; try op finally field = saved }

    override def transform(t: Tree)(using Context): Tree = t match
      case vd: ValDef if vd.symbol.exists && vd.symbol.owner.isClass && nodes.isEntity(vd.symbol.owner) => in(Some(vd))(super.transform(t))
      case closureDef(_) => super.transform(t)
      case _: TypeDef => in(None)(super.transform(t))
      case dd: DefDef => if dd.symbol.isAnonymousFunction then super.transform(t) else in(None)(super.transform(t))
      // 2.13 does not see a call without an argument list either.
      case _: Apply | _: TypeApply if isTagged(t) => tagged(t)
      case Apply(Select(q, n), Nil) if n.toString == "withDerivedTag" && t.symbol.owner == tagClass =>
        transform(q).select(tagClass.info.decl("withDerivedTag$tag".toTermName).symbol).appliedTo(tag(t, None)).withSpan(t.span)
      // Option calls a function at most once.
      case Apply(f, args) if !t.symbol.maybeOwner.derivesFrom(defn.OptionClass) =>
        cpy.Apply(t)(transform(f), args.map { case a @ closureDef(_) => in(None)(super.transform(a)); case a => transform(a) })
      case _ => super.transform(t)

    /** The call with all its arguments, not the parts of it. */
    private def isTagged(t: Tree) = !t.tpe.widen.isInstanceOf[MethodOrPoly] && {
      val m = methPart(t).symbol; m.is(Method) && m.annotations.exists(_.symbol.fullName.toString == "optimus.platform.annotations.withLocationTag") }

    private def tagged(t: Tree)(using Context): Tree =
      val m = methPart(t).symbol
      val name = m.name.toString
      def params(s: Symbol) = s.info.stripPoly match { case mt: MethodType => mt.paramInfos.map(_.classSymbol); case _ => Nil }
      def find(names: List[String], ps: List[Symbol]) =
        names.flatMap(n => m.owner.info.decl(n.toTermName).alternatives).map(_.symbol).filter(s => s != m && params(s) == ps)
      val found = if field.isDefined then find(name :: s"$name$$LT" :: Nil, tagClass :: params(m)) else find(s"$name$$nonRT" :: Nil, params(m))
      found match
        case target :: Nil =>
          if field.isEmpty then alarm(LOCATION_TAG_INVALID_USE(), t.srcPos)
          val tags = field.map(f => tag(t, Some(f))).toList
          def go(t: Tree): Tree = t match
            case Apply(f, args) => f.tpe.widen match
              case _ if termLists(f) == 0 => go(f).appliedToArgs(tags ++ args.map(transform(_)))
              case _ => go(f).appliedToArgs(args.map(transform(_)))
            case TypeApply(f, targs) => go(f).appliedToTypeTrees(targs)
            case Select(q, _) => transform(q).select(target)
            case _: Ident => desugarIdent(t.asInstanceOf[Ident]) match { case Select(q, _) => q.select(target); case _ => ref(target) }
          val call = go(t)
          (if termLists(t) == 0 && field.isDefined then call.appliedToArgs(tags) else call).withSpan(t.span)
        case Nil if field.isEmpty => alarm(ERROR_LOCATION_TAG_MUST_BE_RT(s"${m.owner.name.stripModuleClassSuffix}.$name"), t.srcPos); t
        case _ => alarm(ERROR_LOCATION_TAG_MATCHING_METHOD(found.size, s"${m.owner.name.stripModuleClassSuffix}.$name"), t.srcPos); t
    private def termLists(t: Tree): Int = t match { case Apply(f, _) => termLists(f) + 1; case TypeApply(f, _) => termLists(f); case _ => 0 }

    private def tag(t: Tree, field: Option[ValDef])(using Context): Tree =
      val pos = t.sourcePos
      val apply = tagClass.companionModule.info.decl("apply".toTermName).alternatives.map(_.symbol).find(_.info.paramInfoss.flatten.sizeIs == 7).get

      ref(tagClass.companionModule).select(apply).appliedTo(Literal(Constant(pos.line + 1)), Literal(Constant(pos.column + 1)), Literal(Constant(field.fold("")(_.name.toString))),
        Literal(Constant(pos.source.file.path)), field.fold(Literal(Constant(null)): Tree)(f => This(f.symbol.owner.asClass)), ref(defn.NilModule), ref(defn.NilModule)).withSpan(t.span)
