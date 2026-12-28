package probe

import dotty.tools.dotc.*
import ast.untpd, untpd.*
import core.*, Contexts.*, Names.*, StdNames.*, Flags.*, Decorators.*, Constants.*
import util.SourceFile, util.Spans.Span
import optimus.tools.scalacplugins.entity.reporter.OptimusErrors
import Alarms.alarm

/** What the companion of an entity or event gets for each @key and @indexed member: foo$keyInfo, which finds entities by the value of
 *  foo, and for a @key also makeKey, get and getOption. The types come from the property infos, so this runs before typer. */
abstract class KeyMembers:
  def isEvent(md: MemberDef)(using Context): Boolean
  def annot(md: MemberDef, n: String)(using Context): Option[Tree]
  def path(n: String, sp: Span)(using Context): Tree

  private def isKey(d: MemberDef)(using Context) = annot(d, "optimus.platform.key").isDefined
  private def indexed(d: MemberDef)(using Context): Option[List[Tree]] =
    annot(d, "optimus.platform.indexed").map { case Apply(_, args) => args; case _ => Nil }
  def isKeyed(d: MemberDef)(using Context): Boolean = isKey(d) || indexed(d).isDefined
  def hasKey(cd: TypeDef)(using Context): Boolean = cd.rhs match
    case t: Template => (t.constr.paramss.flatten ++ t.body).exists { case d: ValOrDefDef => isKey(d); case _ => false }
    case _ => false

  /** The value of a boolean annotation argument, by name or position. */
  def flag(args: List[Tree], name: String, pos: Int, default: Boolean): Boolean =
    val positional = args.takeWhile(!_.isInstanceOf[NamedArg])
    args.collectFirst { case NamedArg(n, Literal(Constant(b: Boolean))) if n.toString == name => b }
      .orElse(positional.lift(pos).collect { case Literal(Constant(b: Boolean)) => b }).getOrElse(default)
  private case class Spec(unique: Boolean, secondary: Boolean, queryable: Boolean, byEref: Boolean)
  private def spec(d: MemberDef)(using Context): Spec = indexed(d) match
    case Some(as) => Spec(flag(as, "unique", 0, false), true, flag(as, "queryable", 1, true), flag(as, "queryByEref", 2, false))
    case None => Spec(true, false, true, false)

  def flags(d: MemberDef)(using Context): Long =
    (if isKey(d) then OptimusFlags.Key else 0L) | (if indexed(d).isDefined then OptimusFlags.Indexed else 0L)

  /** The method of IndexPropertyInfoTypes that gives the type of the property info of a key or indexed val. */
  def infoType(d: ValDef, event: Boolean)(using Context): Option[String] = Option.when(isKeyed(d)) {
    val s = spec(d)
    if !s.queryable then "base" else if s.unique then (if event then "eventUnique" else "unique")
    else if event then "eventIndex" else if s.byEref then "eref" else "index"
  }

  /** An index that a subclass overrides would find nothing, as entities are stored under the index of the class that declares it. */
  def finalDefs(cd: TypeDef)(using Context): TypeDef = cd.rhs match
    case t: Template if t.body.exists { case d: DefDef => isKeyed(d); case _ => false } =>
      untpd.cpy.TypeDef(cd)(rhs = untpd.cpy.Template(t)(body = t.body.map {
        case d: DefDef if isKeyed(d) && !d.rhs.isEmpty => untpd.cpy.DefDef(d)(d.name, d.paramss, d.tpt, d.rhs).withMods(d.mods | Final)
        case s => s }))
    case _ => cd

  def members(cd: TypeDef, stats: List[Tree], self: Tree, defined: Set[String])(using Context): List[Tree] =
    val keyed = stats.collect { case d: ValOrDefDef if isKeyed(d) => d }
    if keyed.count(isKey) > 1 then alarm(OptimusErrors.MULTI_PRIMARY_KEY(if isEvent(cd) then "Event" else "Entity", cd.name), cd.srcPos)
    val inherited = collection.mutable.LinkedHashSet[String]()
    val own = stats.collect { case d: ValDef => d.name.toString }.toSet
    keyed.flatMap(d => new Keyed(cd, d, self, own, inherited).trees).filter { case d: MemberDef => !defined(d.name.toString); case _ => true }

  private class Keyed(cd: TypeDef, d: ValOrDefDef, self: Tree, own: Set[String], inherited: collection.mutable.Set[String])(using Context):
    private given SourceFile = ctx.source
    private val sp = d.nameSpan.focus
    private val s = spec(d)
    private val event = isEvent(cd)
    private val name = d.name.toString
    private def me = This(untpd.EmptyTypeIdent)
    private def term(n: String): Tree = n.split('.').foldLeft(Ident(nme.ROOTPKG): Tree)((q, s) => Select(q, s.toTermName))
    private def str(s: String) = Literal(Constant(s))
    private def bool(b: Boolean) = Literal(Constant(b))
    private def sel(q: Tree, n: String) = Select(q, n.toTermName)
    private def list(ts: List[Tree]) = Apply(term("scala.collection.immutable.List"), ts)
    private def noValue(t: Tree) = TypeApply(sel(Literal(Constant(null)), "asInstanceOf"), t :: Nil)
    private def fun(body: Tree => Tree) =
      val x = "arg$".toTermName
      Function(ValDef(x, self, EmptyTree).withFlags(Param) :: Nil, body(Ident(x)))

    /** The parts of the key. */
    private val parts: List[Tree] = d match
      case v: ValDef => Ident(v.name) :: Nil
      case dd: DefDef =>
        if dd.paramss.nonEmpty then alarm(OptimusErrors.KEY_INDEX_MUST_PARAMLESS_DEF(), d.srcPos)
        def strip(t: Tree): Tree = t match { case Block(Nil, e) => strip(e); case Parens(e) => strip(e); case _ => t }
        strip(dd.rhs) match
          case Tuple(ts) => ts.map(strip)
          case Literal(Constant(())) => Nil
          case t @ (_: Ident | _: Select) => t :: Nil
          case t @ Apply(Select(_, n), _) if n.toString == "map" => t :: Nil
          case t if t.isEmpty => t :: Nil
          case t => alarm(OptimusErrors.CANT_GENERATE_INDEX(t.show), d.srcPos); Nil

    private def isOwnProperty(t: Tree) = t match { case Ident(n) => n.isTermName; case Select(_: This | _: Super, _) => true; case _ => false }
    private def onValue(t: Tree): Tree = t match
      case Ident(n) => Select(noValue(self), n)
      case Select(q, n) => Select(onValue(q), n)
      case Apply(f, as) => Apply(onValue(f), as)
      case t => t
    /** Its name and how to pickle it. */
    private def part(t: Tree): (String, Tree) =
      def find(v: Tree) = (name, Apply(term("optimus.platform.pickling.PicklingMacros.findPickler"), v :: Nil))
      t match
        case t if t.isEmpty => find(noValue(d.tpt))
        case Ident(n) => (n.toString, sel(sel(me, n.toString), "pickler"))
        case Select(_: This | _: Super, n) => (n.toString, sel(sel(me, n.toString), "pickler"))
        case t => find(onValue(t))
    private val (names, picklers) = parts.map(part).unzip

    private val keyInfoName = if d.isInstanceOf[ValDef] then name + "$keyInfo" else name
    private val generator =
      val q = if s.queryable then "Queryable" else ""
      // 2.13 gives the unique keys of events no lookup of their own.
      if event then if s.unique then "genEventKeyInfo" else s"gen${q}EventIndexInfo"
      else if s.unique then s"gen${q}EntityKeyInfo"
      else s"gen${q}IndexInfo${if s.queryable && s.byEref then "WithErefFilter" else ""}"

    private def lazyVal(n: String, tpt: Tree, rhs: Tree, flags: FlagSet = EmptyFlags) =
      ValDef(n.toTermName, tpt, rhs).withSpan(sp).withMods(Modifiers(Lazy | flags))
    private def keyInfo =
      val isCollection = Apply(TypeApply(term("optimus.platform.internal.PluginMacros.getIsCollection"), self :: Nil), fun(sel(_, name)) :: Nil)
      val cls = TypeApply(term("scala.Predef.classOf"), self :: Nil)
      val common = (if s.unique then List(bool(s.secondary), bool(!s.secondary)) else Nil) ++ List(isCollection, cls)
      val args = d match
        case _: ValDef => sel(me, name) :: common
        case _ => names match
          case n :: Nil => str(n) :: fun(sel(_, name)) :: picklers.head :: common
          case Nil => Literal(Constant(())) :: fun(sel(_, name)) :: list(Nil) :: common
          case _ => list(names.map(str)) :: fun(sel(_, name)) :: list(picklers) :: common
      lazyVal(keyInfoName, TypeTree(), Apply(term(s"optimus.graph.PluginSupport.$generator"), str(name) :: args))

    // The parameters have the names of members of the companion, hence the references through `this`.
    private def params = names.map(n => ValDef(n.toTermName, Select(sel(me, n), "PropType".toTypeName), EmptyTree).withSpan(sp).withMods(Modifiers(Param)))
    private def newKey =
      val value = names match { case Nil => Literal(Constant(())); case n :: Nil => Ident(n.toTermName); case _ => Tuple(names.map(n => Ident(n.toTermName))) }
      Apply(Select(New(Select(sel(me, keyInfoName), (if s.unique then "UniqueKeyImpl" else "NonUniqueKeyImpl").toTypeName)), nme.CONSTRUCTOR), value :: Nil)
    private def method(n: String, rhs: Tree, annots: List[Tree] = Nil, tps: List[TypeDef] = Nil) =
      DefDef(n.toTermName, List(tps).filter(_.nonEmpty) :+ params, TypeTree(), rhs).withSpan(sp).withMods(Modifiers(d.mods.flags & Private, tpnme.EMPTY, Nil).withAnnotations(annots))
    /** get and get$queued, which nodes call instead. For a class with type parameters there is also a version that takes them. */
    private def getter(n: String, impl: String, result: Tree => Tree): List[Tree] =
      val nodeSync = Apply(Select(New(path("optimus.platform.annotations.nodeSync", sp)), nme.CONSTRUCTOR), Nil).withSpan(sp)
      def get = Apply(term(s"optimus.graph.PluginSupport.$impl"), newKey :: Nil)
      def queued = Apply(term("optimus.platform.nodeFutureOf"), get :: Nil)
      val tps = cd.rhs.asInstanceOf[Template].constr.paramss.collect { case ps @ ((_: TypeDef) :: _) => ps.asInstanceOf[List[TypeDef]] }.flatten
        .map(p => untpd.cpy.TypeDef(p)(p.name, p.rhs).withMods(Modifiers(Param)))
      val plain = List(method(n, get, nodeSync :: Nil), method(n + "$queued", queued))
      if tps.isEmpty then plain else
        def tp = result(AppliedTypeTree(Ident(cd.name), tps.map(p => Ident(p.name))))
        def cast(t: Tree, tp: Tree) = TypeApply(sel(t, "asInstanceOf"), tp :: Nil)
        plain ++ List(method(n + "Typed", cast(get, tp), nodeSync :: Nil, tps),
          method(n + "Typed$queued", cast(queued, AppliedTypeTree(path("optimus.graph.NodeFuture", sp), tp :: Nil)), Nil, tps))

    /** The property infos of a compound key's inherited parts are in the companions of other classes. */
    private def inheritedInfos = parts.filter(isOwnProperty).map(part(_)._1).filter(n => !own(n) && inherited.add(n)).map { n =>
      ValDef(n.toTermName, TypeTree(), Apply(TypeApply(term("optimus.platform.internal.PluginMacros.findInheritPropertyInfoForCompoundKey"), self :: Nil), fun(sel(_, n)) :: Nil))
        .withSpan(sp).withMods(Modifiers(Private)) }

    def trees: List[Tree] =
      val primary = if s.secondary then Nil else
        val kind = if event then "Event" else "Entity"
        val keyInfoRef = if event then Nil
          else lazyVal("$keyInfo", SingletonTypeTree(sel(me, keyInfoName)), sel(me, keyInfoName), Final | Override) :: Nil
        method("makeKey", newKey) :: keyInfoRef ++ getter("get", s"get${kind}ByKeyAtNow", identity)
          ++ getter("getOption", s"get${kind}ByKeyAtNowOption", t => AppliedTypeTree(path("scala.Option", sp), t :: Nil))
      keyInfo :: primary ++ inheritedInfos
