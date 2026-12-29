package probe

import dotty.tools.dotc.*
import ast.{tpd, untpd}
import ast.Trees.*
import core.*, Contexts.*, Names.*, StdNames.*, Symbols.*, Types.*, Flags.*, Decorators.*, Constants.*
import Annotations.*, DenotTransformers.*, Denotations.*, NameKinds.*, NameOps.*
import plugins.*
import util.SourceFile
import optimus.tools.scalacplugins.entity.reporter.OptimusErrors.*
import Alarms.alarm

/** Optimus-style entity transforms on stock dotc.
 *  -P:entityprobe:loom emits null bodies for the synthesized methods, as the 2.13 plugin does in loom mode.
 *  -P:entityprobe:optimus targets the real optimus.platform API instead of the probe's stand-ins in package opt. */
class EntityProbe extends StandardPlugin:
  val name = "entityprobe"
  val description = "spike: Optimus-style entity transforms on stock dotc"
  override def initialize(options: List[String])(using Context): List[PluginPhase] =
    // The interactive compiler has only parser and typer, and scheduling against an absent phase throws.
    val api = if options.contains("optimus") then OptimusApi else ProbeApi
    val nodes = new Nodes(api)
    if ctx.mode.is(Mode.Interactive) then new AdjustAst(api) :: Nil
    else new AdjustAst(api) :: new TypedChecks(nodes) :: new LocationTags(nodes) :: new EmbeddableMembers(nodes) :: new AutoAsync(nodes) :: new GenNodeMethods(options.contains("loom"), nodes) :: new DelayedInitBodies :: new LoomAnnotation(nodes) :: Nil

/** The names the plugin looks for and refers to. */
trait ApiNames:
  def entity: String
  def node: String
  def entityBase: String
  def companionBase: String
  def loom: String
  def nodeLift: String
  /** Methods synthesized for each node, and the class each returns. */
  def synthesized: List[(String, String)]
object ProbeApi extends ApiNames:
  val entity = "opt.entityA"; val node = "opt.nodeA"; val entityBase = "opt.Entity"; val companionBase = "opt.EntityCompanion"
  val loom = "opt.loom"; val nodeLift = "opt.nodeLiftA"
  val synthesized = List("$queued" -> "opt.Node", "$newNode" -> "opt.Node")
object OptimusApi extends ApiNames:
  val entity = "optimus.platform.entity"; val node = "optimus.platform.node"
  val entityBase = "optimus.platform.storable.Entity"; val companionBase = "optimus.platform.storable.EntityCompanionBase"
  val loom = "optimus.platform.loom"; val nodeLift = "optimus.platform.annotations.nodeLift"
  val synthesized = List("$queued" -> "optimus.graph.NodeFuture", "$newNode" -> "optimus.graph.Node")

/** What optimus_adjustast and optimus_propertyinfo do: everything user code can name has to exist before typer. */
class AdjustAst(api: ApiNames) extends PluginPhase:
  import untpd.*
  val phaseName = "optimus_adjustast"
  override val runsAfter = Set("parser")
  override val runsBefore = Set("typer")
  // -Ycheck would type-check the still empty tree at a phase before typer, which leaves JDK classes half loaded.
  override def isCheckable = false
  /** Without this, dotc leaves @node on the constructor parameter or the field of a val, and drops it from the val and its
   *  getter. The 2.13 plugin does the same. */
  private def keepOnGetters()(using Context): Unit =
    for n <- api.node :: (if api eq OptimusApi then List("optimus.platform.indexed", "optimus.platform.key") else Nil) do
      val a = getClassIfDefined(n)
      if a.exists && !a.hasAnnotation(defn.GetterMetaAnnot) then a.addAnnotation(Annotation(defn.GetterMetaAnnot, a.span))

  override def run(using Context): Unit =
    keepOnGetters()
    val unit = ctx.compilationUnit
    if !unit.isJava then
      if api eq OptimusApi then new DefinitionChecks().traverse(unit.untpdTree)
      if !ctx.reporter.hasErrors then unit.untpdTree = Adjust.transform(unit.untpdTree)

  private def simple(n: String) = n.substring(n.lastIndexOf('.') + 1)
  private def annot(md: MemberDef, n: String)(using Context): Option[Tree] = md.mods.annotations.find {
    case Apply(Select(New(t: RefTree), _), _) => t.name.toString == simple(n)
    case _ => false
  }
  private def hasAnnot(md: MemberDef, n: String)(using Context) = annot(md, n).isDefined

  private object Adjust extends UntypedTreeMap:
    /** T => R @node is the type NodeFunction1[T, R]. */
    override def transform(tree: Tree)(using Context): Tree =
     tree match
      case d: MemberDef if (api eq OptimusApi) && hasAnnot(d, "optimus.platform.loomOff") =>
        report.error("@loomOff is not supported in Scala 3, where nodes only run in loom mode", d.srcPos)
      case _ =>
     nested.enter(tree)(super.transform(tree)) match
      case cd @ TypeDef(_, t: Template) if t.body.exists(isRewritten) => untpd.cpy.TypeDef(cd)(rhs = offGraph(t))
      case f @ Function(ps, Annotated(r, Apply(Select(New(t: RefTree), _), _))) if f.isType && (api eq OptimusApi) && t.name.toString == "node" =>
        given SourceFile = ctx.source
        AppliedTypeTree(path(s"optimus.platform.NodeFunction${ps.size}", f.span.focus), ps :+ r).withSpan(f.span)
      case md: ModuleDef if md.impl.body.exists(isRewritten) => transformModule(untpd.cpy.ModuleDef(md)(md.name, offGraph(md.impl)))
      case md: ModuleDef => transformModule(md)
      case other => other
    private def isRewritten(t: Tree)(using Context) = (api eq OptimusApi) && (t match
      case d: DefDef => hasAnnot(d, "optimus.platform.impure")
      case d: ValDef => hasAnnot(d, "optimus.platform.givenAnyRuntimeEnv")
      case _ => false)
    private def transformModule(tree: Tree)(using Context): Tree = tree match
      case md: ModuleDef if api eq OptimusApi =>
        val ds = md.impl.body.collect { case d: DefDef if exposesArgs(d) => d }
        if ds.isEmpty then md
        else
          given SourceFile = ctx.source
          val self = SingletonTypeTree(Ident(md.name)).withSpan(md.nameSpan.focus)
          val infos = if hasAnnot(md, api.entity) then Nil else ds.map(asyncInfo(_, md))
          untpd.cpy.ModuleDef(md)(md.name, untpd.cpy.Template(md.impl)(body = infos ++ md.impl.body ++ ds.map(argsTrait(_, self))))
      case other => other
    /** An @impure method checks that no node calls it. */
    private def offGraph(t: Template)(using Context): Template =
      given SourceFile = ctx.source
      if api ne OptimusApi then t else untpd.cpy.Template(t)(body = t.body.flatMap {
        case d: DefDef if d.name != nme.CONSTRUCTOR && !d.rhs.isEmpty && hasAnnot(d, "optimus.platform.impure") =>
          val check = Apply(term("optimus.platform.EvaluationContext.verifyImpure", d.rhs.span.startPos), Nil).withSpan(d.rhs.span.startPos)
          untpd.cpy.DefDef(d)(rhs = Block(check :: Nil, d.rhs).withSpan(d.rhs.span)) :: Nil
        case d: ValDef if d.mods.is(Lazy) && hasAnnot(d, "optimus.platform.async") && hasAnnot(d, "optimus.platform.givenAnyRuntimeEnv") => asyncLazy(d)
        case s => s :: Nil })
    /** Callers of an @async lazy val wait for its value without blocking a thread. */
    private def asyncLazy(d: ValDef)(using Context): List[Tree] =
      given SourceFile = ctx.source
      val sp = d.nameSpan.focus
      val holder = s"${d.name}$$asyncLazy".toTermName
      val others = d.mods.annotations.filterNot(a => annot(d, "optimus.platform.async").contains(a) || annot(d, "optimus.platform.givenAnyRuntimeEnv").contains(a))
      val access = d.mods.flags & (AccessFlags | Override | Final)
      def method(n: TermName, tpt: Tree, member: String, annots: List[Tree]) =
        DefDef(n, Nil, tpt, Select(Ident(holder), member.toTermName)).withSpan(d.span).withMods(Modifiers(access, d.mods.privateWithin, annots))
      val sync = Apply(Select(New(path("optimus.platform.annotations.nodeSync", sp)), nme.CONSTRUCTOR), Nil).withSpan(sp)
      ValDef(holder, TypeTree(), Apply(term("optimus.platform.asyncLazyWithAnyRuntimeEnv", sp), d.rhs :: Nil)).withSpan(sp).withMods(Modifiers(Lazy | PrivateLocal)) ::
        method(d.name, d.tpt, "deref", sync :: others) ::
        method((d.name.toString + "$queued").toTermName, if d.tpt.isEmpty then TypeTree() else AppliedTypeTree(path("optimus.graph.NodeFuture", sp), d.tpt :: Nil), "deref$queued", Nil) :: Nil

    override def transformStats(trees: List[Tree], owner: Symbol)(using Context): List[Tree] =
      val out = super.transformStats(trees, owner).map {
        case md: ModuleDef if (api eq OptimusApi) && hasAnnot(md, api.entity) => entityObject(md)
        case cd @ TypeDef(_, t: Template) if (api eq OptimusApi) && hasAnnot(cd, api.entity) => untpd.cpy.TypeDef(cd)(rhs = withBacking(t))
        case other => other
      } match { case ts => if api eq OptimusApi then embeddables(ts) else ts }
      val all = addEntityMembers(out)
      if (api eq OptimusApi) && nested.atTopLevel then nested.addShared(all) else all
    private def addEntityMembers(out: List[Tree])(using Context): List[Tree] =
      val entities = out.collect { case cd: TypeDef if cd.rhs.isInstanceOf[Template] && (hasAnnot(cd, api.entity) || isEvent(cd)) => cd.name.toString -> cd }.toMap
      if entities.isEmpty then out
      else
        val modules = out.collect { case m: ModuleDef => m.name.toString }.toSet
        out.flatMap {
          case cd @ TypeDef(cname, t: Template) if entities.contains(cname.toString) =>
            given SourceFile = ctx.source
            val sp = cd.nameSpan.focus
            val cd1 = queries.annotated(if isEvent(cd) then keys.finalDefs(eventClass(cd)) else keys.finalDefs(
              cpy.TypeDef(cd)(rhs = cpy.Template(t)(parents = t.parents :+ path(if (api eq OptimusApi) && hasAnnot(cd, "scala.inline") then "optimus.platform.storable.InlineEntity" else api.entityBase, sp))).withMods(if api eq OptimusApi then metadata(cd, "Entity") else cd.mods)))
            if modules(cname.toString) then cd1 :: Nil
            else ModuleDef(cname.toTermName,
              Template(emptyConstructor, companionBase(cd, sp, alone = true) :: Nil, Nil, EmptyValDef, companionMembers(cd, Set.empty))).withSpan(sp)
              .withMods(Modifiers(cd.mods.flags & AccessFlags, cd.mods.privateWithin, Nil)) :: cd1 :: Nil
          case md @ ModuleDef(mname, impl) if entities.contains(mname.toString) =>
            given SourceFile = ctx.source
            val cd = entities(mname.toString)
            val defined = impl.body.collect { case d: MemberDef => d.name.toString }.toSet
            untpd.cpy.ModuleDef(md)(mname, cpy.Template(impl)(
              parents = impl.parents :+ companionBase(cd, md.nameSpan.focus),
              body = impl.body ++ companionMembers(cd, defined))).withMods(md.mods) :: Nil
          case other => other :: Nil
        }

  /** @embeddable types extend Embeddable, and their companions a base class that knows their name or their subtypes. */
  private def embeddables(trees: List[Tree])(using Context): List[Tree] =
    given SourceFile = ctx.source
    val embeddable = "optimus.platform.embeddable"
    val classes = trees.collect { case cd @ TypeDef(n, _: Template) if hasAnnot(cd, embeddable) => n.toString -> cd }.toMap
    val modules = trees.collect { case m: ModuleDef => m.name.toString }.toSet
    def base(cd: TypeDef, sp: util.Spans.Span) = path(s"optimus.platform.storable.Embeddable${if cd.mods.is(Trait) then "Trait" else ""}CompanionBase", sp)
    def extend(t: Template, p: Tree, members: List[Tree] = Nil) = untpd.cpy.Template(t)(parents = t.parents :+ p, body = t.body ++ members)
    if classes.isEmpty && !trees.exists { case m: ModuleDef => hasAnnot(m, embeddable); case _ => false } then trees
    else trees.flatMap {
      case cd @ TypeDef(n, t: Template) if classes.contains(n.toString) =>
        val sp = cd.nameSpan.focus
        val cd1 = untpd.cpy.TypeDef(cd)(rhs = extend(t, path("optimus.platform.storable.Embeddable", sp))).withMods(metadata(cd, "Embeddable"))
        if modules(n.toString) then cd1 :: Nil
        else ModuleDef(n.toTermName, Template(emptyConstructor, base(cd, sp) :: Nil, Nil, EmptyValDef, queries.embeddableMembers(cd, selfType(cd)))).withSpan(sp)
          .withMods(Modifiers(cd.mods.flags & AccessFlags, cd.mods.privateWithin, Nil)) :: cd1 :: Nil
      case md: ModuleDef =>
        val sp = md.nameSpan.focus
        val p = if hasAnnot(md, embeddable) then Some(path("optimus.platform.storable.Embeddable", sp)) else classes.get(md.name.toString).map(base(_, sp))
        p.fold(md)(p => untpd.cpy.ModuleDef(md)(md.name, extend(md.impl, p, classes.get(md.name.toString).toList.flatMap(cd => queries.embeddableMembers(cd, selfType(cd))))).withMods(if hasAnnot(md, embeddable) then metadata(md, "Embeddable") else md.mods)) :: Nil
      case other => other :: Nil
    }

  /** The Java annotation that core reads by reflection, for example to tell stored entities from others. */
  private def metadata(md: MemberDef, kind: String)(using Context): Modifiers =
    given SourceFile = ctx.source
    val sp = md.nameSpan.focus
    val args = List("isStorable" -> isStoredClass(md), "isTrait" -> md.mods.is(Trait), "isObject" -> md.isInstanceOf[ModuleDef])
      .collect { case (n, true) => NamedArg(n.toTermName, Literal(Constant(true))) } ++ storageArgs(md)
    md.mods.withAddedAnnotation(Apply(Select(New(path(s"optimus.platform.annotations.internal.${kind}MetaDataAnnotation", sp)), nme.CONSTRUCTOR), args).withSpan(sp))
  /** How the store treats the class: whether it keeps projected or text search columns, or only one time axis, and the version of its fields. */
  private def storageArgs(md: MemberDef)(using Context): List[Tree] =
    given SourceFile = ctx.source
    def args(annotation: String) = annot(md, "optimus.platform." + annotation).toList.collect { case Apply(_, as) => as.collect { case NamedArg(n, v) => n.toString -> v } }.flatten
    def booleans(annotation: String, names: String*) = args(annotation).collect { case (n, v) if names.contains(n) => NamedArg(n.toTermName, v) }
    if hasAnnot(md, "optimus.platform.embeddable") then booleans("embeddable", "projected")
    else booleans("stored", "projected", "fullTextSearch", "monoTemporal") ++ args("entity").collect { case ("schemaVersion", v) =>
      List(NamedArg("slotNumber".toTermName, v), NamedArg("explicitSlotNumber".toTermName, Literal(Constant(true)))) }.flatten
  private def isStoredClass(md: MemberDef)(using Context) = hasAnnot(md, "optimus.platform.stored")

  /** The vals of a stored entity that are not nodes have property infos too. Other entities have none for these. */
  private def propertyVals(stats: List[Tree])(using Context): List[ValDef] = stats.collect {
    case d: ValDef if (api eq OptimusApi) && !hasAnnot(d, api.node) && !d.mods.isOneOf(Lazy | Mutable) && !d.mods.isAllOf(PrivateLocal) => d }

  private def isEvent(md: MemberDef)(using Context) = (api eq OptimusApi) && hasAnnot(md, "optimus.platform.event")
  private object keys extends KeyMembers:
    def isEvent(md: MemberDef)(using Context) = AdjustAst.this.isEvent(md)
    def annot(md: MemberDef, n: String)(using Context) = if api eq OptimusApi then AdjustAst.this.annot(md, n) else None
    def path(n: String, sp: util.Spans.Span)(using Context) = AdjustAst.this.path(n, sp)

  private object queries extends QueryMembers:
    def annot(md: MemberDef, n: String)(using Context) = keys.annot(md, n)
    def path(n: String, sp: util.Spans.Span)(using Context) = AdjustAst.this.path(n, sp)

  /** An event takes its valid time as an extra constructor argument. Versioning calls foo$init for a field that a stored event lacks. */
  private def eventClass(cd: TypeDef)(using Context): TypeDef =
    given SourceFile = ctx.source
    val sp = cd.nameSpan.focus
    val t = cd.rhs.asInstanceOf[Template]
    def withValidTime(d: DefDef, mods: Modifiers): DefDef =
      val vals = d.paramss.collect { case vs @ ((_: ValDef) :: _) => vs; case Nil => Nil }
      val vt = ValDef("validTime".toTermName, path("java.time.Instant", sp), term("optimus.platform.storeContext", sp)).withSpan(sp).withMods(mods)
      val clauses = if vals.isEmpty then d.paramss :+ List(vt) else d.paramss.init :+ (d.paramss.last.asInstanceOf[List[ValDef]] :+ vt)
      untpd.cpy.DefDef(d)(d.name, clauses.asInstanceOf[List[ParamClause]], d.tpt, d.rhs)
    val concrete = !cd.mods.isOneOf(Trait | Abstract)
    val constr = if concrete then withValidTime(t.constr, Modifiers(ParamAccessor | Override)) else t.constr
    val members = t.constr.paramss.flatten.collect { case v: ValDef => v } ++ t.body.collect { case v: ValDef => v }
    val defaults = t.constr.paramss.flatten.collect { case v: ValDef if !v.rhs.isEmpty => ValDef(v.name, v.tpt, v.rhs).withSpan(sp) }
    val inits = members.filter(v => !v.rhs.isEmpty && !v.mods.isAllOf(PrivateLocal | ParamAccessor)).flatMap { v =>
      val name = v.name.toString + "$init"
      val missing = Apply(term("optimus.graph.PluginSupport.disabledConstructorDefaultValues", sp), Literal(Constant(v.name.toString)) :: Nil)
      Option.when(!t.body.exists { case d: DefDef => d.name.toString == name; case _ => false })(
        DefDef(name.toTermName, List(Nil), v.tpt, Block(defaults, If(term("optimus.versioning.RuntimeConstants.allowConstructorDefaultValuesInVersioning", sp), v.rhs, missing)))
          .withSpan(sp).withMods(Modifiers(Synthetic | (v.mods.flags & Override))))
    }
    val body = t.body.map { case d: DefDef if concrete && d.name == nme.CONSTRUCTOR => withValidTime(d, Modifiers(Param)); case s => s }
    untpd.cpy.TypeDef(cd)(rhs = untpd.cpy.Template(t)(constr = constr, parents = t.parents :+ path("optimus.platform.BusinessEvent", sp), body = inits ++ body))
  private def term(n: String, sp: util.Spans.Span)(using Context): Tree =
    given SourceFile = ctx.source
    n.split('.').foldLeft(Ident(nme.ROOTPKG): Tree)((q, s) => Select(q, s.toTermName)).withSpan(sp)

  /** An entity object holds its own property infos. They are called foo_info, since the object also has the node foo, and come
   *  first, so that code in the body can call nodes. */
  private def entityObject(md: ModuleDef)(using Context): Tree =
    given SourceFile = ctx.source
    val sp = md.nameSpan.focus
    checkOwner(md)
    val handlers = tweakHandlers(md.impl.body)
    val infos0 = propertyNodes(md.impl.body).map(info(Nil, SingletonTypeTree(Ident(md.name)).withSpan(sp), _, "_info", handlers = handlers))
    val infos = if nested.isNested then nested.share(md, infos0, isObject = true) else infos0
    untpd.cpy.ModuleDef(md)(md.name, untpd.cpy.Template(md.impl)(
      parents = md.impl.parents :+ path(api.entityBase, sp), body = infos ++ md.impl.body)).withMods(metadata(md, "Entity"))

  private def exposesArgs(d: DefDef)(using Context) = List("node", "async").flatMap(annot(d, _)).exists {
    case Apply(_, args) => args.exists { case NamedArg(n, Literal(Constant(true))) => n.toString == "exposeArgTypes"; case _ => false }
    case _ => false }

  /** foo$node, which scheduler plugins match on to read the arguments of a node. The agent makes the class of the node implement it. */
  private def argsTrait(d: DefDef, self: Tree)(using Context): Tree =
    given SourceFile = ctx.source
    val sp = d.nameSpan.focus
    val tps = d.paramss.collect { case ps @ ((_: TypeDef) :: _) => ps.asInstanceOf[List[TypeDef]] }.flatten.map(p => p.name -> bound(p)).toMap
    val pin = new UntypedTreeMap:
      override def transform(t: Tree)(using Context) = t match { case Ident(n: TypeName) if tps.contains(n) => tps(n); case _ => super.transform(t) }
    val args = d.paramss.flatten.collect { case v: ValDef => DefDef(v.name.asTermName, Nil, pin.transform(v.tpt), EmptyTree).withSpan(sp) }
    TypeDef((d.name.toString + "$node").toTypeName,
      Template(emptyConstructor, AppliedTypeTree(path("optimus.graph.CompletableNode", sp), pin.transform(d.tpt)).withSpan(sp) :: Nil, Nil, EmptyValDef, DefDef("entity".toTermName, Nil, self, EmptyTree).withSpan(sp) :: args))
      .withSpan(sp).withMods(Modifiers((d.mods.flags & AccessFlags).toTypeFlags | Trait, d.mods.privateWithin, Nil))

  /** foo_info for an @async method outside an entity, which is where a scheduler plugin is set. */
  private def asyncInfo(d: DefDef, md: ModuleDef)(using Context): Tree =
    given SourceFile = ctx.source
    val sp = d.nameSpan.focus
    val cls = Select(Ident(md.name), "getClass".toTermName)
    ValDef((d.name.toString + "_info").toTermName, TypeTree(), Apply(Select(New(path("optimus.graph.AsyncNodeTaskInfo", sp)), nme.CONSTRUCTOR),
      cls :: Literal(Constant(d.name.toString)) :: Literal(Constant(OptimusFlags.NotNode | OptimusFlags.DontCache)) :: Nil)).withSpan(sp)
      .withMods(Modifiers(d.mods.flags & AccessFlags, d.mods.privateWithin, Nil))

  private val nested = new NestedInfos
  private def checkOwner(md: MemberDef)(using Context): Unit =
    if nested.isLocal then alarm(if isEvent(md) then METHOD_LOCAL_EVENT() else METHOD_LOCAL_ENTITY(), md.srcPos)
    else if !nested.atTopLevel && isEvent(md) then alarm(INNER_EVENT(), md.srcPos)
    else if nested.isNested && isStoredClass(md) then alarm(INNER_ENTITY_MUST_TRANSIENT(md.name), md.srcPos)

  /** A tweaked value of a @backed def foo is stored with the entity, in the val backed$foo. A tweak of foo becomes a tweak of that val. */
  private def withBacking(t: Template)(using Context): Template =
    given SourceFile = ctx.source
    untpd.cpy.Template(t)(body = t.body.flatMap {
      case d: DefDef if hasAnnot(d, "optimus.platform.backed") =>
        val sp = d.nameSpan.focus
        val name = ("backed$" + d.name).toTermName
        val x = "x$0".toTermName
        val value = ValDef(name, AppliedTypeTree(path("scala.Option", sp), d.tpt :: Nil), term("scala.None", sp)).withSpan(sp).withMods(d.mods.withFlags(d.mods.flags &~ Method))
        val tweak = Apply(Select(Ident(name), ":=".toTermName), Apply(term("scala.Some", sp), Ident(x) :: Nil) :: Nil)
        val handler = DefDef((d.name.toString + "_:=").toTermName, (ValDef(x, d.tpt, EmptyTree).withSpan(sp).withMods(Modifiers(Param)) :: Nil) :: Nil,
          TypeTree(), Apply(term("optimus.platform.Tweaks", sp), tweak :: Nil)).withSpan(sp).withMods(Modifiers(d.mods.flags, d.mods.privateWithin, Nil))
        val rhs = If(Select(Ident(name), "isDefined".toTermName), Select(Ident(name), "get".toTermName), d.rhs).withSpan(d.rhs.span)
        untpd.cpy.DefDef(d)(d.name, d.paramss, d.tpt, rhs) :: value :: handler :: Nil
      case s => s :: Nil })

  /** The nodes of these names have a method foo_:=, which replaces a tweak of foo by others. */
  private def tweakHandlers(stats: List[Tree])(using Context): Set[String] =
    if api ne OptimusApi then Set.empty
    else
      stats.collect { case d: DefDef if d.name.toString.endsWith("_:=") => d.name.toString.stripSuffix("_:=") }.toSet

  /** Overloaded nodes have no property info. */
  private def propertyNodes(stats: List[Tree])(using Context): List[ValOrDefDef] =
    val nodes = stats.collect { case d: ValOrDefDef if hasAnnot(d, api.node) && !d.mods.isAllOf(PrivateLocal) => d }
    nodes.filter(d => nodes.count(_.name == d.name) == 1)

  private def opt(sp: util.Spans.Span)(using Context) = Select(Ident(nme.ROOTPKG), "opt".toTermName).withSpan(sp)
  /** A fully qualified reference to a class. */
  private def path(n: String, sp: util.Spans.Span)(using Context): Tree =
    val parts = n.split('.')
    Select(parts.init.foldLeft(Ident(nme.ROOTPKG): Tree)((q, s) => Select(q, s.toTermName)), parts.last.toTypeName).withSpan(sp)
  private def tparams(t: Template)(using Context) = t.constr.paramss.collect { case ps @ ((_: TypeDef) :: _) => ps.asInstanceOf[List[TypeDef]] }.flatten
  private def companionBase(cd: TypeDef, sp: util.Spans.Span, alone: Boolean = false)(using Context) =
    val tps = tparams(cd.rhs.asInstanceOf[Template])
    val self = if tps.isEmpty then Ident(cd.name).withSpan(sp)
               else AppliedTypeTree(Ident(cd.name).withSpan(sp), tps.map(_ => TypeBoundsTree(EmptyTree, EmptyTree).withSpan(sp))).withSpan(sp)
    val base = if isEvent(cd) then "optimus.platform.storable.EventCompanionBase"
      else if !keys.hasKey(cd) then api.companionBase
      else if alone then "optimus.platform.storable.KeyedEntityCompanionCls" else "optimus.platform.storable.KeyedEntityCompanionBase"
    AppliedTypeTree(path(base, sp), self).withSpan(sp)

  /** The class applied to the bounds of its type parameters. */
  private def selfType(cd: TypeDef)(using Context): Tree =
    given SourceFile = ctx.source
    val tps = tparams(cd.rhs.asInstanceOf[Template])
    if tps.isEmpty then Ident(cd.name) else AppliedTypeTree(Ident(cd.name), tps.map(bound))
  private def companionMembers(cd: TypeDef, defined: Set[String])(using Context): List[Tree] =
    given SourceFile = ctx.source
    val t = cd.rhs.asInstanceOf[Template]
    val tps0 = tparams(t)
    val self = selfType(cd)
    val members = t.constr.paramss.flatten ++ t.body
    if api eq OptimusApi then checkOwner(cd)
    val handlers = tweakHandlers(members)
    val types = t.body.collect { case d: TypeDef => d.name: Name }.toSet
    val infos0 = propertyNodes(members).filter(d => !defined(d.name.toString)).map(info(tps0, self, _, "", stored = isStoredClass(cd) || isEvent(cd), handlers = handlers, types = types)) ++
      propertyVals(members).filter(d => (isStoredClass(cd) || isEvent(cd) || keys.isKeyed(d) || hasAnnot(d, "optimus.platform.stored")) && !defined(d.name.toString)).map(info(tps0, self, _, "", isEvent(cd), isStoredClass(cd) || isEvent(cd))) ++
      keys.members(cd, members, self, defined) ++ (if api eq OptimusApi then queries.members(cd, self) else Nil)
    val infos = if (api eq OptimusApi) && nested.isNested then nested.share(cd, infos0, isObject = false) else infos0
    // A forwarder for the constructor, with its default arguments, as @entity classes have today.
    // One for each constructor, beside any that the user wrote.
    val ctors = t.constr :: t.body.collect { case d: DefDef if d.name == nme.CONSTRUCTOR => d }
    def applyDefs(constr0: DefDef): List[Tree] =
      val constr = if !isEvent(cd) then constr0 else
        val vt = ValDef("validTime".toTermName, path("java.time.Instant", cd.nameSpan.focus), term("optimus.platform.storeContext", cd.nameSpan.focus)).withSpan(cd.nameSpan.focus).withMods(Modifiers(Param))
        val (tpss, vss) = constr0.paramss.partition { case (_: TypeDef) :: _ => true; case _ => false }
        untpd.cpy.DefDef(constr0)(constr0.name, (tpss :+ (vss.flatten :+ vt)).asInstanceOf[List[ParamClause]], constr0.tpt, constr0.rhs)
      if (api ne OptimusApi) && (defined("apply") || (constr0 ne t.constr) || constr.mods.is(Private)) then Nil
      else
        val sp = cd.nameSpan.focus
        // A class declared without a parameter list is still created with ().
        val own = constr.paramss.filter { case (_: TypeDef) :: _ => false; case _ => true }
        val clauses = List(tparams(t)).filter(_.nonEmpty) ++ (if own.isEmpty then List(Nil) else own)
        def paramss = clauses.map(_.map {
          case v: ValDef  => cpy.ValDef(v)().withMods(Modifiers(v.mods.flags & (GivenOrImplicit | Erased) | Param))
          case p: TypeDef => cpy.TypeDef(p)().withMods(Modifiers(Param))
        }).asInstanceOf[List[ParamClause]]
        val tps = tparams(t)
        val tp = if tps.isEmpty then Ident(cd.name) else AppliedTypeTree(Ident(cd.name), tps.map(p => Ident(p.name)))
        val vargs = paramss.collect { case vs @ ((_: ValDef) :: _) => vs.asInstanceOf[List[ValDef]]; case Nil => Nil }
        def create = vargs.foldLeft(Select(New(tp), nme.CONSTRUCTOR): Tree)((f, vs) =>
          val a = Apply(f, vs.map(v => v.tpt match
            case PostfixOp(_, op) if op.name == tpnme.raw.STAR => Typed(Ident(v.name), Ident(tpnme.WILDCARD_STAR))
            case _ => Ident(v.name)))
          if vs.exists(_.mods.is(Given)) then a.setApplyKind(ApplyKind.Using) else a)
        // Not Synthetic: IntelliJ hides synthetic methods that it reads from TASTy, and users call these.
        def factory(name: String, rhs: Tree, annots: String*) =
          DefDef(name.toTermName, paramss, if api eq OptimusApi then tp else TypeTree(), rhs).withSpan(sp).withMods(Modifiers(constr.mods.flags & AccessFlags, constr.mods.privateWithin, Nil).withAnnotations(
            annots.toList.map(a => Apply(Select(New(path(a, sp)), nme.CONSTRUCTOR), Nil).withSpan(sp))))
        if api ne OptimusApi then factory("apply", create) :: Nil
        else
          val tmp = "tmp$".toTermName
          val unique = Block(
            ValDef(tmp, TypeTree(), create) :: Apply(Select(Ident(tmp), "mkUnique".toTermName), Nil) :: Nil, Ident(tmp))
          val auto = "optimus.platform.annotations.autoGenCreation"
          if isEvent(cd) then factory("uniqueInstance", create, auto, "optimus.platform.impure") :: Nil
          else factory("apply", create, auto) :: factory("uniqueInstance", unique, auto, "optimus.platform.impure") :: Nil
    def projected = DefDef("projected".toTermName, Nil, TypeTree(), Literal(Constant(
      annot(cd, "optimus.platform.event").exists { case Apply(_, args) => keys.flag(args, "projected", 0, false); case _ => false }))).withSpan(cd.nameSpan.focus).withMods(Modifiers(Final))
    infos ++ (if isEvent(cd) then projected :: Nil else Nil) ++ (if cd.mods.is(Case) || cd.mods.is(Abstract) || cd.mods.is(Trait) then Nil else ctors.flatMap(applyDefs))

  // Substituted syntactically: with block-local aliases the alias symbols leak into the inferred type of the val.
  private def bound(p: TypeDef)(using Context): Tree = p.rhs match
    case TypeBoundsTree(_, h, _) if !h.isEmpty => h
    case ContextBounds(TypeBoundsTree(_, h, _), _) if !h.isEmpty => h
    case _ => given SourceFile = ctx.source; Select(Select(Ident(nme.ROOTPKG), nme.scala), tpnme.Any)

  /** val foo = PropertyInfoN.mk((e: E) => e.foo). Eta expansion supplies the parameter types, so types that are only in
   *  scope inside the class work, and inferred results need no special support. Type parameters are pinned to their bounds. */
  private def info(clsTps: List[TypeDef], self: Tree, d: ValOrDefDef, suffix: String, event: Boolean = false, stored: Boolean = false, handlers: Set[String] = Set.empty, types: Set[Name] = Set.empty)(using Context): Tree =
    given SourceFile = ctx.source
    val sp = d.nameSpan.focus
    val (defTps, vss0) = d match
      case dd: DefDef => (dd.paramss.collect { case ps @ ((_: TypeDef) :: _) => ps.asInstanceOf[List[TypeDef]] }.flatten,
                          dd.paramss.collect { case vs @ ((_: ValDef) :: _) => vs.asInstanceOf[List[ValDef]]; case Nil => Nil })
      case _ => (Nil, Nil)
    val e = "e$".toTermName
    // A type declared in the class is only in scope there, so what the info says about one has to go through the instance.
    val viaInstance = new UntypedTreeMap:
      override def transform(t: Tree)(using Context) = t match
        case Ident(n: TypeName) if types(n) => Select(Ident(e), n)
        case _ => super.transform(t)
    def defBound(p: TypeDef) = if types.isEmpty then bound(p) else viaInstance.transform(bound(p))
    val pins = (clsTps.map(p => p.name -> bound(p)) ++ defTps.map(p => p.name -> defBound(p))).toMap
    val pin = new UntypedTreeMap:
      override def transform(t: Tree)(using Context) = t match
        case Ident(n: TypeName) if pins.contains(n) => pins(n)
        case Ident(n: TypeName) if types(n) => Select(Ident(e), n)
        case _ => super.transform(t)
    // A context bound is a parameter too.
    val evidence = defTps.flatMap(p => p.rhs match { case ContextBounds(_, cxs) => cxs.map(p -> _); case _ => Nil }).zipWithIndex.map { case ((p, c), i) =>
      ValDef(s"evidence$$$i".toTermName, AppliedTypeTree(c match { case ContextBoundTypeTree(t, _, _) => t; case t => t }, Ident(p.name) :: Nil), EmptyTree).withMods(Modifiers(Given)) }
    val vss = if evidence.isEmpty then vss0 else if vss0.nonEmpty && vss0.last.exists(_.mods.isOneOf(GivenOrImplicit)) then vss0.init :+ (evidence ++ vss0.last) else vss0 :+ evidence
    val sel0 = Select(Ident(e), d.name)
    val sel = if defTps.isEmpty then sel0 else TypeApply(sel0, defTps.map(defBound))
    val arity = vss.map(_.size)
    val explicit = vss.flatten.exists(v => v.mods.isOneOf(GivenOrImplicit) || v.tpt.isInstanceOf[ByNameTypeTree]) || vss.size > 1 || arity == List(0)
    val body =
      if !explicit then sel
      else vss.foldLeft(sel: Tree)((f, vs) =>
        val a = Apply(f, vs.map(v => Ident(v.name)))
        if vs.exists(_.mods.isOneOf(GivenOrImplicit)) then a.setApplyKind(ApplyKind.Using) else a)
    def strip(t: Tree) = t match { case ByNameTypeTree(r) => r; case t => t }
    val inner = if explicit && vss.flatten.nonEmpty then
      Function(vss.flatten.map(v => ValDef(v.name, pin.transform(strip(v.tpt)), EmptyTree).withFlags(Param)), body) else body
    val fn = Function(ValDef(e, self, EmptyTree).withFlags(Param) :: Nil, inner)
    val name = Literal(Constant(d.name.toString))
    // There is no property info class for a method whose types refer to its parameters.
    def dependent = { val ps = vss.flatten.map(_.name).toSet; (d.tpt :: vss.flatten.map(_.tpt)).exists(_.existsSubTree { case Ident(n) => ps(n.toTermName) && n.isTermName; case _ => false }) }
    val mk = if api ne OptimusApi then Apply(Select(Select(opt(sp), s"PropertyInfo${arity.sum}".toTermName), "mk".toTermName), name :: fn :: Nil)
      else
        val isNode = hasAnnot(d, api.node)
        val tweak = annot(d, api.node).exists { case Apply(_, args) => args.exists { case NamedArg(n, Literal(Constant(true))) => n.toString == "tweak"; case _ => false }; case _ => false }
        val handled = d.isInstanceOf[DefDef] && handlers(d.name.toString)
        // Otherwise the node can only be tweaked for one instance.
        val propertyTweak = tweak && !handled && !hasAnnot(d, "optimus.platform.byInstanceOnly") && (d.tpt match { case Ident(n) => !clsTps.exists(_.name == n) && !nested.isTypeParam(n); case _ => true })
        val flags = (if tweak then OptimusFlags.Tweakable else 0L) | (if d.isInstanceOf[ValDef] && !event then OptimusFlags.DontCache else 0L) | keys.flags(d) | (if handled then OptimusFlags.TweakHandler else 0L)
          | (if d.rhs.isEmpty && !d.mods.is(ParamAccessor) then OptimusFlags.IsAbstract else 0L)
          | (if isNode then 0L else OptimusFlags.NotNode) | (if d.isInstanceOf[ValDef] && (stored || hasAnnot(d, "optimus.platform.stored")) && !hasAnnot(d, "scala.transient") then OptimusFlags.Stored else 0L)
          | OptimusFlags.annotations.collect { case (n, f) if hasAnnot(d, "optimus.platform." + n) => f }.sum
        // @stored(childToParent = true): the children are stored apart from the parent, and can be used to look it up.
        val linked = annot(d, "optimus.platform.stored").exists { case Apply(_, args) => args.exists { case NamedArg(n, Literal(Constant(true))) => n.toString == "childToParent"; case _ => false }; case _ => false }
        val indexed = d match { case v: ValDef => keys.infoType(v, event); case _ => None }
        val keyed = indexed.orElse(Option.when(linked)(if !isNode then "linkedVal" else if propertyTweak then "linkedTwk" else "linked"))
        val sig = Select(List("optimus", "graph", if keyed.isEmpty then "PropertyInfoTypes" else "IndexPropertyInfoTypes").foldLeft(Ident(nme.ROOTPKG): Tree)((q, s) => Select(q, s.toTermName)),
          s"${keyed.getOrElse(if propertyTweak then "twk" else if isNode then "info" else "val")}${arity.sum}".toTermName)
        if dependent then Apply(Select(New(path("optimus.graph.GenPropertyInfo", sp)), nme.CONSTRUCTOR), name :: Literal(Constant(flags)) :: Nil)
        else Apply(sig, name :: Literal(Constant(flags)) :: fn :: Nil)
    ValDef((d.name.toString + suffix).toTermName, TypeTree(), mk).withSpan(sp).withMods(Modifiers(d.mods.flags & AccessFlags, d.mods.privateWithin, Nil))

/** Bits of NodeTaskInfo. */
object OptimusFlags { val NotNode = 1L; val Stored = 1L << 2; val Tweakable = 1L << 1; val DontCache = 1L << 8; val IsAbstract = 1L << 9
  val TweakHandler = 1L << 7; val Indexed = 1L << 3; val Key = 1L << 4
  val ScenarioIndependent = 1L << 5
  val annotations = List("scenarioIndependent" -> ScenarioIndependent, "givenRuntimeEnv" -> (1L << 6), "job" -> (1L << 10), "recursive" -> (1L << 11)) }

/** Which methods are nodes, and what their synthesized counterparts look like. */
class Nodes(val api: ApiNames):
  val Suffixes = api.synthesized.map(_._1)
  val optimus = api eq OptimusApi
  def nodeAnnot(using Context) = getClassIfDefined(api.node)
  def entityAnnot(using Context) = getClassIfDefined(api.entity)
  def isEntity(s: Symbol)(using Context) = s.isClass && entityAnnot.exists && s.hasAnnotation(entityAnnot)
  def isEvent(s: Symbol)(using Context) = optimus && s.isClass && s.annotations.exists(_.symbol.fullName.toString == "optimus.platform.event")
  def isEntityOrEvent(s: Symbol)(using Context) = isEntity(s) || isEvent(s)
  def isStored(s: Symbol)(using Context) = s.isClass && s.annotations.exists(_.symbol.fullName.toString == "optimus.platform.stored")
  def isEmbeddable(s: Symbol)(using Context) = s.isClass && s.annotations.exists(_.symbol.fullName.toString == "optimus.platform.embeddable")
  /** A val that the DAL stores. */
  def isStoredVal(s: Symbol)(using Context): Boolean =
    optimus && s.isTerm && !s.isOneOf(Method | Lazy | Mutable | Module) && !s.isAllOf(PrivateLocal) && s.maybeOwner.isClass && !s.owner.is(ModuleClass) &&
      (if isEvent(s.owner) then s.name.toString != "validTime" else isEntity(s.owner) && (isStored(s.owner) || s.annotations.exists(_.symbol.fullName.toString == "optimus.platform.stored")))
  /** A stored val that refers to an entity. Reading one from an entity may have to load it, so it is a node. */
  private val blocking = collection.mutable.Map[Symbol, Boolean]()
  def isBlocking(s: Symbol)(using Context): Boolean =
    optimus && s.isTerm && s.maybeOwner.isClass && !s.is(JavaDefined) && isEntityOrEvent(s.owner) &&
      blocking.getOrElseUpdate(s, atPhase(ctx.base.typerPhase.next)(isStoredVal(s) && mentionsEntity(s.info.widenExpr)))
  def isLazyVal(s: Symbol)(using Context): Boolean = isBlocking(s) && isEntity(s.owner)

  private def mentionsEntity(tp: Type)(using Context): Boolean =
    val entity = requiredClass("optimus.platform.storable.Entity")
    val holder = getClassIfDefined("optimus.platform.storable.ReferenceHolder")
    val seen = collection.mutable.Set[Symbol]()
    def embeddable(s: Symbol): Boolean = s.isClass && seen.add(s) && (
      isEmbeddable(s) && s.primaryConstructor.exists && s.primaryConstructor.info.stripPoly.paramInfoss.flatten.exists(mentions(_))
        || s.is(Trait) && s.children.exists(c => embeddable(c.moduleClass.orElse(c))))
    def mentions(tp: Type): Boolean = new TypeAccumulator[Boolean] {
      def apply(found: Boolean, t: Type) =
        found || !t.isBottomType && !(holder.exists && t.derivesFrom(holder)) &&
          (t.derivesFrom(entity) || embeddable(t.dealias.typeSymbol) ||
            // The prefix of a type parameter is the class that declares it, often an entity.
            !t.dealias.typeSymbol.is(TypeParam) && foldOver(false, t.dealias))
    }.apply(false, tp)
    mentions(tp) || mentions(tp.bounds.hi)

  /** A node val with a value, whose field the agent expects to be called foo$impl. */
  def isStoredNode(s: Symbol)(using Context) = isDirect(s) && !s.isOneOf(Method | Deferred | Lazy)
  def isDirect(s: Symbol)(using Context): Boolean =
    s.isTerm && !s.isConstructor && s.maybeOwner.isClass && !s.is(JavaDefined) && nodeAnnot.exists && (s.hasAnnotation(nodeAnnot) || isAsync(s) || isBlocking(s))
  /** An @async method is a node that is never cached, so it has the same counterparts. The agent skips a class where they are missing. */
  def isAsync(s: Symbol)(using Context): Boolean = optimus && s.is(Method) && { val a = getClassIfDefined("optimus.platform.async"); a.exists && s.hasAnnotation(a) }
  /** super$foo, which PostTyper adds for super.foo in traits, where foo is a node. */
  def accessedNode(acc: Symbol)(using Context): (Name, Name) = acc.name.unexpandedName match
    case SuperAccessorName(ExpandPrefixName(n, mix)) => (n, mix)
    case SuperAccessorName(n) => (n, nme.EMPTY)
    case _ => (nme.EMPTY, nme.EMPTY)
  def isSuperAccessor(s: Symbol)(using Context): Boolean =
    s.isTerm && s.is(Method) && s.maybeOwner.isClass && s.name.unexpandedName.is(SuperAccessorName) && {
      val (n, _) = accessedNode(s)
      s.owner.asClass.info.parents.exists(_.member(n).hasAltWith(d => isDirect(d.symbol) && d.symbol.signature.paramsSig == s.signature.paramsSig))
    }

  /** The node behind inline$foo, which dotc adds when an inline method calls a node foo that its callers cannot see.
   *  If foo is not a member of the class that has the accessor, the first parameter of the accessor is the receiver. */
  def inlineTarget(acc: Symbol)(using Context): Option[(Symbol, Boolean)] =
    if !(acc.isTerm && acc.is(Method) && acc.maybeOwner.isClass) then None
    else acc.name.unexpandedName match
      case InlineAccessorName(n) =>
        val (base, withReceiver) = n match { case UniqueInlineName(b, _) => (b, true); case _ => (n, false) }
        val params = acc.info.stripPoly.paramInfoss.flatten
        val from = if withReceiver then params.headOption.getOrElse(NoType) else acc.owner.thisType
        val args = if withReceiver then params.drop(1) else params
        from.member(base).alternatives.map(_.symbol)
          .find(s => isDirect(s) && { val ps = from.memberInfo(s).stripPoly.paramInfoss.flatten; ps.corresponds(args)((a, b) => TypeErasure.erasure(a) =:= TypeErasure.erasure(b)) })
          .map((_, withReceiver))
      case _ => None
  def isInlineAccessor(s: Symbol)(using Context) = inlineTarget(s).isDefined
  def isAccessor(s: Symbol)(using Context): Boolean = isSuperAccessor(s) || isInlineAccessor(s)
  def isNode(s: Symbol)(using Context) = isDirect(s) || isAccessor(s)

  def nameFor(m: Symbol, suffix: String)(using Context): TermName =
    if isInlineAccessor(m) then
      def add(n: Name): TermName = n match
        case ExpandedName(p, u) => ExpandedName(p, add(u).asSimpleName)
        case InlineAccessorName(UniqueInlineName(b, i)) => InlineAccessorName(UniqueInlineName((b.toString + suffix).toTermName, i))
        case InlineAccessorName(b) => InlineAccessorName((b.toString + suffix).toTermName)
        case other => (other.toString + suffix).toTermName
      val u = add(m.name.unexpandedName)
      if m.name.is(ExpandedName) then u.expandedName(m.owner) else u
    else if !isSuperAccessor(m) then (m.name.toString + suffix).toTermName
    else
      val (n, mix) = accessedNode(m)
      val n1 = (n.toString + suffix).toTermName
      val base = SuperAccessorName(if mix.isEmpty then n1 else ExpandPrefixName(n1, mix.toTermName))
      if m.owner.is(Trait) then base.expandedName(m.owner) else base

  def nodeInfo(tp: Type, suffix: String)(using Context): Type =
    val cls = requiredClass(api.synthesized.toMap.apply(suffix))
    def wrap(tp: Type) =
      val n = cls.typeRef.appliedTo(tp.widen)
      // $newNode is also the key that tweaks use.
      if optimus && suffix == "$newNode" then AndType(n, requiredClass("optimus.graph.NodeKey").typeRef.appliedTo(tp.widen)) else n
    def go(tp: Type): Type = tp match
      case pt: PolyType   => pt.derivedLambdaType(resType = pt.resType match { case l: LambdaType => go(l); case r => MethodType(Nil, wrap(r.widenExpr)) })
      case mt: MethodType => mt.derivedLambdaType(resType = mt.resType match { case l: LambdaType => go(l); case r => wrap(r) })
      case other          => MethodType(Nil, wrap(other.widenExpr))
    go(tp)

  /** The synthesized counterpart of node m; overloads are told apart by parameter signature. */
  def counterpart(m: Symbol, suffix: String)(using Context): Symbol =
    val alts = m.owner.info.decl(nameFor(m, suffix)).alternatives.map(_.symbol)
    if alts.sizeIs <= 1 then alts.headOption.getOrElse(NoSymbol)
    else 
      val sig = nodeInfo(m.info, suffix).signature.paramsSig
      val target = if m.name == m.targetName then nameFor(m, suffix).toString else m.targetName.toString + suffix
      alts.find(a => a.signature.paramsSig == sig && a.targetName.toString == target).getOrElse(NoSymbol)

/** What optimus_generatenodemethods does. foo$queued and foo$newNode are absent from TASTy and the API,
 *  but present on symbols loaded from earlier compilation runs. */
class GenNodeMethods(loom: Boolean, nodes: Nodes) extends PluginPhase, InfoTransformer:
  self =>
  import tpd.*, nodes.*
  private val optimusEntities = new OptimusEntities(nodes)
  private val metadataFiles = new MetadataFiles(nodes)
  override def changesParents = nodes.optimus
  val phaseName = "optimus_generatenodemethods"
  override val runsAfter = Set("postInlining")
  override val runsBefore = Set("staging")
  override def changesMembers = true

  /** dotc drops a private val that nothing reads, but core looks up the infos of private nodes too. On 2.13 they are public. */
  override def transform(ref: SingleDenotation)(using Context): SingleDenotation = super.transform(ref) match
    case d: SymDenotations.SymDenotation if optimus && d.is(Private) && d.isTerm && !d.is(Method) && d.maybeOwner.is(ModuleClass) && optimusEntities.applies(d.owner)
        && optimusEntities.isInfo(d.symbol) => d.copySymDenotation(initFlags = d.flags &~ Private)
    case d => d

  def transformInfo(tp: Type, sym: Symbol)(using Context): Type = tp match
    // Forcing annotations of the standard library from here is cyclic, and it has no nodes.
    case ci: ClassInfo if !sym.is(JavaDefined) && !sym.is(Package) && (sym.isDefinedInCurrentRun || !sym.enclosingPackageClass.fullName.toString.startsWith("scala")) =>
      val nodes = ci.decls.toList.filter(isNode)
      if optimus && optimusEntities.applies(sym) then optimusEntities.transformInfo(addNodes(ci, sym, nodes), sym)
      else addNodes(ci, sym, nodes)
    case _ => tp

  /** Whether a counterpart overrides anything takes the base types of its class, and dotc may still be computing those when it
   *  asks for the members, so this is only found out when the counterpart is used. */
  private class Counterpart(m: Symbol, suffix: String) extends entityprobe.LateInfo:
    def computeInfo(d: SymDenotations.SymDenotation)(using Context): Type = atPhase(self) {
      val isDefault = m.name.is(DefaultGetterName) // dotc does not mark these as overriding
      // Also when m implements an abstract method without saying `override`. The counterparts of a @nodeSync method are written by hand.
      if m.allOverriddenSymbols.exists(o => isDefault && isNode(o) || o.owner.info.decl(nameFor(m, suffix)).exists) then d.setFlag(Override)
      // foo overrides a method that is not a node, so nothing has foo$queued yet, but another trait may add one as well.
      else if m.is(Override) || isDefault then d.addAnnotation(Annotation(defn.UncheckedOverrideAnnot, m.span))
      nodeInfo(m.info, suffix)
    }

  private def addNodes(ci: ClassInfo, sym: Symbol, all: List[Symbol])(using Context): ClassInfo =
      // A module built without the plugin, such as dal_core, writes foo$queued by hand and has no foo$newNode.
      val nodes = if sym.isDefinedInCurrentRun then all else all.filterNot(m => ci.decls.lookup(nameFor(m, "$queued")).exists)
      if nodes.isEmpty then ci
      else
        val ds = ci.decls.cloneScope
        for m <- nodes; suffix <- Suffixes do
          val q = newSymbol(sym, nameFor(m, suffix), (m.flags & (AccessFlags | Deferred | Artifact)) | Method | Synthetic, new Counterpart(m, suffix), m.privateWithin, m.coord)
          if m.name != m.targetName && !isAccessor(m) then
            q.addAnnotation(Annotation(defn.TargetNameAnnot, Literal(Constant(m.targetName.toString + suffix)), m.span))
          ds.enter(q)
        ci.derivedClassInfo(decls = ds).asInstanceOf[ClassInfo]

  override def prepareForUnit(tree: Tree)(using Context): Context =
    if optimus then optimusEntities.findNested(tree)
    ctx

  override def runOn(units: List[CompilationUnit])(using Context): List[CompilationUnit] =
    val out = super.runOn(units)
    if optimus then metadataFiles.write()
    out

  /** Quoted code is lifted where it is spliced, as only then are its arguments known. */
  private object Quoted extends util.Property.Key[Boolean]
  private def inQuote(using Context) = ctx.property(Quoted).contains(true)
  override def prepareForQuote(tree: Quote)(using Context): Context = ctx.fresh.setProperty(Quoted, true)
  override def prepareForSplice(tree: Splice)(using Context): Context = ctx.fresh.setProperty(Quoted, false)

  override def transformTemplate(t: Template)(using Context): Tree =
    val cls = ctx.owner.enclosingClass.asClass
    val extra = t.body.collect { case d: ValOrDefDef if isNode(d.symbol) =>
      val m = d.symbol
      atPhase(self.next) {
        Suffixes.map { suffix =>
          val q0 = counterpart(m, suffix)
          assert(q0.exists, i"no $suffix for $m: ${m.info} in ${m.owner}, among ${m.owner.info.decl(nameFor(m, suffix)).alternatives.map(_.symbol.info.show)}")
          val q = q0.asTerm
          if isInlineAccessor(m) then DefDef(q, forwardToNode(m, suffix)).withSpan(d.span.focus)
          else if q.is(Deferred) || isAccessor(m) then DefDef(q, EmptyTree).withSpan(d.span.focus)
          else DefDef(q, paramss =>
            if loom then Literal(Constant(null))
            else
              val call = paramss.filter(_.nonEmpty || m.info.stripPoly.isInstanceOf[MethodType]).foldLeft(This(cls).select(m): Tree) { (f, ps) =>
                if ps.headOption.exists(_.isType) then f.appliedToTypeTrees(ps)
                else f.appliedToArgs(ps.map(p => if p.tpe.widen.isRepeatedParam then seqToRepeated0(ref(p.symbol)) else p)) }
              New(requiredClass(api.synthesized.toMap.apply(suffix)).typeRef.appliedTo(call.tpe.widen), call :: Nil)).withSpan(d.span.focus)
        }
      }
    }
    if optimus then metadataFiles.add(cls, t)
    val t1 = if extra.isEmpty then t else cpy.Template(t)(body = t.body ++ extra.flatten)
    if !optimus then t1 else atPhase(self.next) {
      optimusEntities.sharedInfos(if optimusEntities.applies(cls) then optimusEntities.transformTemplate(t1, cls) else t1, cls) }

  /** inline$foo$queued(x) = this.foo$queued(x), or receiver.foo$queued(x). The agent only supplies bodies for nodes. */
  private def forwardToNode(m: Symbol, suffix: String)(paramss: List[List[Tree]])(using Context): Tree =
    val (target, withReceiver) = atPhase(self)(inlineTarget(m).get)
    val targs = paramss.takeWhile(_.headOption.exists(_.isType)).flatten
    val vals = paramss.dropWhile(_.headOption.exists(_.isType))
    val (qual, argss) = if withReceiver then (vals.head.head, vals.head.tail :: vals.tail) else (This(m.owner.asClass), vals)
    val ownTargs = targs.takeRight(atPhase(self)(target.info match { case p: PolyType => p.paramNames.size; case _ => 0 }))
    val q = qual.select(counterpart(target, suffix))
    val q1 = if ownTargs.isEmpty then q else q.appliedToTypeTrees(ownTargs)
    val arity = q1.tpe.widen.paramInfoss.map(_.size)
    val given_ = argss.flatten.map(p => if p.tpe.widen.isRepeatedParam then seqToRepeated0(p) else p)
    arity.foldLeft((q1: Tree, given_)) { case ((f, rest), n) => (f.appliedToArgs(rest.take(n)), rest.drop(n)) }._1

  /** opt.Api.asNode(x.foo(1)) stands in for node lifting: it becomes x.foo$queued(1). */
  override def prepareForApply(tree: Apply)(using Context): Context = if optimus then optimusEntities.prepareApply(tree) else ctx
  override def transformApply(tree: Apply)(using Context): Tree = if inQuote then tree else if optimus then optimusEntities.transformApply(tree, queued) else tree match
    case Apply(TypeApply(f, _), arg :: Nil) if f.symbol.name.toString == "asNode" => queued(arg, "$queued").getOrElse(tree)
    case _ => tree

  private def seqToRepeated0(t: Tree)(using Context): Tree =
    Typed(t, TypeTree(t.tpe.widen))

  private def queued(t: Tree, suffix: String)(using Context): Option[Tree] =
    def handWritten(s: Symbol): Symbol =
      if !s.is(Method) || !s.annotations.exists(_.symbol.name.toString == "nodeSync") then NoSymbol
      else s.owner.info.decl((s.name.toString + suffix).toTermName).alternatives.map(_.symbol)
        .find(a => a.info.stripPoly.paramInfoss.flatten.corresponds(s.info.stripPoly.paramInfoss.flatten)((x, y) => TypeErasure.erasure(x) =:= TypeErasure.erasure(y))).getOrElse(NoSymbol)
    def go(t: Tree): Option[Tree] = t match
      case Apply(f, args)      => go(f).map(_.appliedToArgs(args))
      case TypeApply(f, targs) => go(f).map(_.appliedToTypeTrees(targs))
      case id: Ident if isNode(id.symbol) => desugarIdent(id) match { case s: Select => go(s); case _ => None }
      case Select(q, _) if isNode(t.symbol) => Some(q.select(counterpart(t.symbol, suffix)).withSpan(t.span))
      // The $queued and $newNode of a @nodeSync method are written by hand.
      case id: Ident if optimus && handWritten(id.symbol).exists => desugarIdent(id) match { case s: Select => go(s); case _ => None }
      case Select(q, _) if optimus && handWritten(t.symbol).exists => Some(q.select(handWritten(t.symbol)).withSpan(t.span))
      case _ => None
    t match
      case Block(stats, e)        => queued(e, suffix).map(cpy.Block(t)(stats, _))
      case t @ Inlined(c, bs, e)  => queued(e, suffix).map(cpy.Inlined(t)(c, bs, _))
      case Typed(e, _)            => queued(e, suffix)
      case _ => atPhase(self.next) { go(t).map(_.ensureApplied) }

/** What optimus_constructors does for loom: tells the agent which calls are nodes and which methods are lifted lambdas.
 *  Runs last, since only then are lambda names and owners final. */
class LoomAnnotation(nodes: Nodes) extends PluginPhase, IdentityDenotTransformer:
  self =>
  private val storedFields = new StoredFields(nodes)
  private val classRecords = new ClassRecords(nodes)
  import tpd.*, nodes.*
  val phaseName = "optimus_loom"
  override val runsAfter = Set("repeatableAnnotations")
  override val runsBefore = Set("genBCode")
  private def loomCls(using Context) = getClassIfDefined(api.loom)
  private def liftCls(using Context) = getClassIfDefined(api.nodeLift)

  private def callsNodes(cls: Symbol)(using Context) =
    atPhase(ctx.base.typerPhase.next)(isEntity(cls)) || cls.asClass.info.decls.exists(s => isDirect(s) || isLibraryNode(s))

  /** Classes that hold the body of a lambda from a nested class that calls nodes. A lambda that doesn't use the inner object moves out to the outermost class. */
  private var hosts = Set[Symbol]()
  override def prepareForUnit(tree: Tree)(using Context): Context =
    val moved = collection.mutable.Map[Symbol, Set[Symbol]]()
    val start = collection.mutable.Set[Symbol]()
    if loomCls.exists then tree.foreachSubTree {
      case td: TypeDef if td.isClassDef =>
        if callsNodes(td.symbol) then start += td.symbol
        td.rhs.foreachSubTree {
          case c: Closure if c.meth.symbol.owner != td.symbol => moved(td.symbol) = moved.getOrElse(td.symbol, Set()) + c.meth.symbol.owner
          case Apply(f, _) if f.symbol.is(Method) && atPhase(ctx.base.typerPhase.next)(f.symbol.paramSymss.flatten.exists(_.hasAnnotation(liftCls))) => start += td.symbol
          case _ =>
        }
      case _ =>
    }
    var next = start.toSet.flatMap(moved.getOrElse(_, Set())); hosts = Set()
    while next.nonEmpty do { hosts ++= next; next = next.flatMap(moved.getOrElse(_, Set())) -- hosts }
    ctx

  override def transformTypeDef(td: TypeDef)(using Context): Tree =
    if td.isClassDef && loomCls.exists then
      val nodes, immutables = collection.mutable.TreeSet[(String, String)]()
      val others = collection.mutable.Set[(String, String)]()
      val signatures = collection.mutable.Map[(String, String), collection.mutable.TreeSet[String]]()
      val lambdas = collection.mutable.TreeSet[(String, Int)]()
      def bin(s: Symbol) = s.asClass.fullName.mangledString.replace('.', '/')
      def immutable(tp: Type) = tp.widen.classSymbol match
        case c if c.exists && !c.isPrimitiveValueClass => immutables += ((bin(c), ""))
        case _ =>
      def isUserEntity(s: Symbol) = atPhase(ctx.base.typerPhase.next)(isEntity(s))
      // A lambda that boxes is reached through a bridge. The agent wants the name of the lambda itself.
      val adapted = collection.mutable.Map[Symbol, Symbol]()
      td.rhs.foreachSubTree {
        case d: DefDef if d.symbol.name.toString.contains("$anonfun$adapted") =>
          d.rhs.foreachSubTree { case Apply(f, _) if f.symbol.name.toString.contains("$anonfun") => adapted(d.symbol) = f.symbol; case _ => }
        case _ =>
      }
      new TreeTraverser:
        def traverse(t: Tree)(using Context) =
          t match
            case Return(e, _) => return traverse(e) // the second part names the method that returns
            case s: RefTree if s.symbol.exists && s.symbol.owner.isClass =>
              val (recv, qtp) = s match
                case Select(q, _) => (q.tpe.widen.classSymbol, q.tpe)
                case _ => s.tpe match
                  case TermRef(prefix, _) if prefix.widen.classSymbol.exists => (prefix.widen.classSymbol, prefix)
                  case _ => (s.symbol.owner, s.symbol.owner.typeRef)
              if isUserEntity(recv) then immutable(qtp)
              val m = s.symbol
              // Calls to inline and super accessors are left out, so they run one after another. The agent drops the class prefix from a
              // name before it adds $queued. Without the prefix, accessors of a class and its subclass could clash.
              // 2.13 leaves out super accessors as well.
              // As on 2.13, a node that returns Unit isn't listed: the agent can't queue a call that leaves no value.
              val isCall = !m.info.finalResultType.isRef(defn.UnitClass) &&
                (isLibraryNode(m) || atPhase(ctx.base.typerPhase.next)(isDirect(m) && (!isAsync(m) || m.name.is(DefaultGetterName))))
              if !isCall then (if m.is(Method) then others += ((bin(recv), m.name.mangledString)))
              else
                nodes += ((bin(recv), m.name.mangledString))
                signatures.getOrElseUpdate((bin(recv), m.name.mangledString), collection.mutable.TreeSet()) += descriptor(m)
                s.symbol.info.paramInfoss.flatten.foreach(immutable)
                immutable(s.symbol.info.finalResultType)
            case Apply(f, args) if f.symbol.is(Method) =>
              val params = atPhase(ctx.base.typerPhase.next)(f.symbol.paramSymss.flatten.filter(_.isTerm))
              if params.sizeCompare(args) == 0 then
                params.zip(args).foreach { (p, a) =>
                  if p.hasAnnotation(liftCls) then a.foreachSubTree {
                    case c: Closure =>
                      val meth = adapted.getOrElse(c.meth.symbol, c.meth.symbol)
                      // The closure itself is positioned at the end of the lambda.
                      val point = meth.span.point
                      val column = point - c.source.startOfLine(point) + 1
                      val sign = if classIdCls.exists && p.hasAnnotation(classIdCls) then -1 else 1
                      lambdas += ((meth.name.mangledString, sign * column))
                    case _ =>
                  }
                }
            case _ =>
          traverseChildren(t)
      .traverse(td.rhs)
      // As on 2.13, a class that only calls nodes from ordinary methods is left alone.
      if lambdas.nonEmpty || callsNodes(td.symbol) || hosts(td.symbol) then
        val cls = loomCls.asClass
        def strs(xs: Iterable[String]) = JavaSeqLiteral(xs.map(x => Literal(Constant(x))).toList, TypeTree(defn.StringType))
        val byName = Map[String, Tree](
          "nodes" -> strs(nodes.groupBy(_._1).toList.sortBy(_._1).flatMap((o, ms) => o :: ms.toList.flatMap(k =>
            // Signatures are only given where some overloads are not nodes.
            k._2 :: (if others(k) then signatures(k).toList else Nil)))),
          "immutables" -> strs(immutables.toList.map(_._1)),
          "lambdas" -> strs(lambdas.toList.map(_._1)),
          "lcn" -> JavaSeqLiteral(lambdas.toList.map(l => Literal(Constant(l._2))), TypeTree(defn.IntType)))
        val ctor = New(cls.typeRef).select(cls.primaryConstructor)
        val names = atPhase(ctx.base.typerPhase)(cls.primaryConstructor.info.paramNamess.flatten.map(_.toString))
        td.symbol.addAnnotation(Annotation(Apply(ctor, names.map(byName))))
    if td.isClassDef && optimus then finishOptimus(td) else td

  private def isFactory(s: Symbol)(using Context) =
    val auto = getClassIfDefined("optimus.platform.annotations.autoGenCreation")
    auto.exists && atPhase(ctx.base.typerPhase.next)(s.hasAnnotation(auto))
  private def classIdCls(using Context) = getClassIfDefined("optimus.platform.annotations.withNodeClassID")
  /** On 2.13 every node is marked @nodeSync, and so are the methods of core that behave like nodes. */
  private def isLibraryNode(s: Symbol)(using Context) =
    val sync = getClassIfDefined("optimus.platform.annotations.nodeSync")
    optimus && s.is(Method) && sync.exists && atPhase(ctx.base.typerPhase.next) {
      s.hasAnnotation(sync) && !s.info.finalResultType.isRef(defn.UnitClass) &&
        !List("optimus.platform.impure", "optimus.platform.async").exists(a => { val c = getClassIfDefined(a); c.exists && s.hasAnnotation(c) })
    }
  private def descriptor(s: Symbol)(using Context): String =
    def one(tp: Type): String = tp.widenDealias match
      case defn.ArrayOf(elem) => "[" + one(elem)
      case JavaArrayType(elem) => "[" + one(elem)
      case t if t.classSymbol.isPrimitiveValueClass => 
        Map("Unit" -> "V", "Boolean" -> "Z", "Char" -> "C", "Byte" -> "B", "Short" -> "S", "Int" -> "I", "Long" -> "J", "Float" -> "F", "Double" -> "D")(t.classSymbol.name.toString)
      case t => "L" + t.classSymbol.asClass.fullName.mangledString.replace('.', '/') + ";"
    s.info.paramInfoss.flatten.map(one).mkString("(", "", ")") + one(s.info.finalResultType)

  /** Names the fields of node vals as the agent expects, and adds the annotations that core and the agent read. */
  private def finishOptimus(td: TypeDef)(using Context): Tree =
    val cls = td.symbol.asClass
    val decls = cls.info.decls.toList
    def java(n: String, s: Symbol, set: Set[String] = Set.empty) =
      val c = getClassIfDefined(n)
      if c.exists && !s.hasAnnotation(c) then
        // A wildcard stands for the default of an annotation element.
        val ctor = c.primaryConstructor.info
        val elems = ctor.paramNamess.flatten.zip(ctor.paramInfoss.flatten).map((n, tp) => if set(n.toString) then Literal(Constant(true)) else Underscore(tp))
        s.addAnnotation(Annotation(New(c.typeRef, elems).withSpan(s.span)))
    val fieldNodes = atPhase(ctx.base.typerPhase.next)(cls.info.decls.toList.filter(isStoredNode).map(_.name.toString).toSet)
    for s <- decls if s.is(Method) do
      if atPhase(ctx.base.typerPhase.next)(isDirect(s)) then java("optimus.platform.annotations.nodeSync", s)
    // dotc makes a private node public if another class uses it. Its counterparts have to follow.
    for s <- decls if s.is(Method) && !s.is(Private) && atPhase(ctx.base.typerPhase.next)(isDirect(s) && s.is(Private)); suffix <- Suffixes do
      val typerName = atPhase(ctx.base.typerPhase.next)(s.name.toString)
      for q <- cls.info.decl((typerName + suffix).toTermName).alternatives.map(_.symbol) if q.is(Private) && q.info.paramInfoss.corresponds(s.info.paramInfoss)((a, b) => a.corresponds(b)(_ =:= _)) do
        q.copySymDenotation(initFlags = q.flags &~ Private).installAfter(self)
    for s <- decls if s.is(Method) && isBlocking(s) && isEvent(cls) do java(api.node, s)
    classRecords.add(cls)
    val user = atPhase(ctx.base.typerPhase.next)(isEntity(cls) || cls.is(ModuleClass) && isEntity(cls.companionClass))
    if user then
      // Marks code that no one wrote, for coverage tools.
      for s <- decls if s.is(Method) && (s.isOneOf(Synthetic | Bridge) || s.name.is(DefaultGetterName) || isFactory(s) || fieldNodes(s.name.toString)) do java("optimus.platform.annotations.internal.Generated", s)
    if isEvent(cls) then cpy.TypeDef(td)(rhs = storedFields.transform(td.rhs.asInstanceOf[Template], cls)(using ctx.withPhase(self), self))
    else if !user then td
    else if cls.is(ModuleClass) then
      if atPhase(ctx.base.typerPhase.next)(isEntity(cls)) then java("optimus.platform.annotations.internal.EntityMetaDataAnnotation", cls, Set("isObject"))
      if fieldNodes.isEmpty then td else cpy.TypeDef(td)(rhs = storedFields.transform(td.rhs.asInstanceOf[Template], cls)(using ctx.withPhase(self), self))
    else
      java("optimus.platform.annotations.internal.EntityMetaDataAnnotation", cls)
      cpy.TypeDef(td)(rhs = storedFields.transform(td.rhs.asInstanceOf[Template], cls)(using ctx.withPhase(self), self))
