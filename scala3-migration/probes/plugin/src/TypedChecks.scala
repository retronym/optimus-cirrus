package probe

import dotty.tools.dotc.*
import ast.tpd
import core.*, Contexts.*, Names.*, StdNames.*, Symbols.*, Types.*, Flags.*, Decorators.*, Constants.*
import Annotations.*, NameOps.*
import plugins.PluginPhase
import util.SrcPos
import optimus.tools.scalacplugins.entity.reporter.OptimusErrors.*
import optimus.tools.scalacplugins.entity.reporter.OptimusNonErrorMessages
import OptimusNonErrorMessages.{CALL_ON_GRAPH_IN_CTOR, CALL_ON_GRAPH_IN_CTOR_SUPER, MUTABLE_NODE_PARAMS, MUTABLE_NODE_RETTYPES, SI_CALL_NONSI, SI_CALL_NONSI_NOT_NODE, TWEAK_IN_SI_CONTEXT}
import Alarms.alarm

/** The rules that need types: what an entity, event or embeddable class may extend, what may override what, and which nodes a key or a tweak
 *  can refer to. This runs before PostTyper, which drops annotations from vals. */
class TypedChecks(nodes: Nodes) extends PluginPhase:
  import tpd.*, nodes.isEmbeddable
  val phaseName = "optimus_refchecks"
  override val runsAfter = Set("typer")
  override val runsBefore = Set("posttyper")
  override def isEnabled(using Context) = nodes.optimus

  override def runOn(units: List[CompilationUnit])(using Context): List[CompilationUnit] =
    if getClassIfDefined("optimus.platform.async").exists then new DefaultArguments().annotate(units.filterNot(_.isJava))
    val checked = super.runOn(units)
    if getClassIfDefined("optimus.platform.annotations.valAccessor").exists then units.filterNot(_.isJava).foreach(u => new StoredVals().traverse(u.tpdTree))
    checked

  override def run(using Context): Unit =
    val unit = ctx.compilationUnit
    if !unit.isJava && getClassIfDefined("optimus.platform.storable.Entity").exists then
      new Checker().traverse(unit.tpdTree); new ContextChecker().traverse(unit.tpdTree); new ExportChecker(topLevel = true).traverse(unit.tpdTree)

  private def ann(s: Symbol, n: String)(using Context): Option[Annotation] = s.annotations.find(_.symbol.fullName.toString == n)
  private def has(s: Symbol, names: String*)(using Context) = s.annotations.exists(a => names.contains(a.symbol.name.toString.stripPrefix("_")) && a.symbol.fullName.toString.startsWith("optimus."))
  private def value(s: Symbol, annot: String, name: String)(using Context): Option[Any] =
    s.annotations.find(a => a.symbol.name.toString.stripPrefix("_") == annot && a.symbol.fullName.toString.startsWith("optimus.")).flatMap(
      _.arguments.collectFirst { case NamedArg(n, Literal(Constant(v))) if n.toString == name => v })
  private def flag(s: Symbol, annot: String, name: String)(using Context) = value(s, annot, name).contains(true)

  private def entityCls(using Context) = requiredClass("optimus.platform.storable.Entity")
  private def eventCls(using Context) = requiredClass("optimus.platform.BusinessEvent")
  private def isEntity(s: Symbol)(using Context) = s.isClass && s != entityCls && s.derivesFrom(entityCls) && s != defn.NothingClass && s != defn.NullClass
  private def isEvent(s: Symbol)(using Context) = s.isClass && s != eventCls && s.derivesFrom(eventCls) && s != defn.NothingClass && s != defn.NullClass &&
    s.fullName.toString != "optimus.platform.BusinessEventImpl"
  private def isEntityOrEvent(s: Symbol)(using Context) = isEntity(s) || isEvent(s)
  private def isStoredEntity(s: Symbol)(using Context) = isEntity(s) && has(s, "stored")
  private def isKeyed(s: Symbol)(using Context) = has(s, "key", "indexed")
  /** core writes @nodeSync where it is compiled without the plugin. */
  private def isNode(s: Symbol)(using Context) = !s.isConstructor && has(s, "node", "async", "nodeSync")
  private def tweak(s: Symbol)(using Context): Option[Any] = value(s, "node", "tweak")
  private def isTweakable(s: Symbol)(using Context) = tweak(s).contains(true)
  private def kind(s: Symbol)(using Context) = if isEvent(s) then "@event" else "@entity"
  private def isVal(s: Symbol)(using Context) = s.isTerm && !s.isOneOf(Method | Mutable | Module)
  private def inlineEntity(using Context) = requiredClass("optimus.platform.storable.InlineEntity")
  /** Whether a method takes the node itself, not its value. */
  private def isLifted(m: Symbol, p: Name)(using Context) = has(m, "nodeLift", "nodeLiftByName", "nodeLiftByValue") || m.paramSymss.flatten.exists(s => s.name == p && has(s, "nodeLift", "nodeLiftByName", "nodeLiftByValue"))
  private def isCollection(tp: Type)(using Context) = tp.derivesFrom(defn.ArrayClass) || tp.derivesFrom(requiredClass("scala.collection.Iterable"))

  private def isIndependent(s: Symbol)(using Context) = has(s, "scenarioIndependent", "scenarioIndependentInternal")
  /** A call of a node that scenario-independent code cannot make. */
  private def dependsOnScenario(s: Symbol)(using Context) =
    isNode(s) && !isIndependent(s) && !has(s, "scenarioIndependentTransparent") && (isTweakable(s) || !isVal(s))

  /** Makes the method behind a default argument that calls a node @async, so the callers do not wait for it on their thread, and the rules for
   *  calls of nodes apply to it. This comes before pickling, so callers in other modules see it as well. */
  private class DefaultArguments(using Context):
    private val getters = collection.mutable.ListBuffer[DefDef]()
    private object find extends TreeTraverser:
      def traverse(t: Tree)(using Context) = t match
        case d: DefDef if d.name.is(NameKinds.DefaultGetterName) && d.symbol.owner.isClass => getters += d
        case _ => traverseChildren(t)

    /** What the argument calls, apart from what it passes on as a closure or by name. */
    private def calls(t: Tree): List[Symbol] = new TreeAccumulator[List[Symbol]] {
      def apply(l: List[Symbol], t: Tree)(using Context) = t match
        case Apply(f, args) => f.tpe.widen match
          case mt: MethodType => args.zip(mt.paramInfos).foldLeft(apply(l, f)) { case (l, (a, p)) =>
            if p.isInstanceOf[ExprType] || defn.isFunctionType(p) then l else apply(l, a) }
          case _ => foldOver(l, t)
        case t: RefTree if t.isTerm && t.symbol.exists => foldOver(t.symbol :: l, t)
        case _ => foldOver(l, t)
    }.apply(Nil, t)

    def annotate(units: List[CompilationUnit]): Unit =
      units.foreach(u => find.traverse(u.tpdTree))
      // A default argument can use another one.
      while getters.toList.count { d =>
        val s = d.symbol
        def overridden = s.owner.info.parents.iterator.map(p => s.matchingMember(p)).filter(m => m.exists && isNode(m)).take(1).toList
        !isNode(s) && {
          val called = calls(d.rhs)
          val nodes = called.filter(isNode) match { case Nil => overridden; case found => found }
          nodes.nonEmpty && {
            def add(name: String) =
              val c = requiredClass(s"optimus.platform.$name")
              s.addAnnotation(Annotation(c, c.primaryConstructor.info.firstParamTypes.map(_ => Literal(Constant(false))), d.span))
            add("async")
            if !nodes.exists(dependsOnScenario) then add("scenarioIndependent")
            if (nodes ++ called).exists(has(_, "impure", "aspirationallyimpure")) then add("impure")
            true } }
      } > 0 do ()

  /** Marks the vals that the DAL stores and those that are nodes. The DAL schema and the shapes for versioning find the fields of an entity by these annotations,
    * on its getters, so each annotation of Optimus says that it is for the getter. Unless it does, reflection finds it on the field, or for a val parameter nowhere. */
  private class StoredVals(using Context) extends TreeTraverser:
    private val stored = requiredClass("optimus.platform.stored"); private val accessor = requiredClass("optimus.platform.annotations.valAccessor")
    private def isInternal(c: Symbol) = c.owner.fullName.toString == "optimus.platform.annotations.internal"
    /** What an alias such as projected says its annotation is for. Scala 3 heeds that only where it is written out. */
    private def aliasMetas(t: Tree): List[ClassSymbol] =
      def metas(tp: Type): List[ClassSymbol] = tp.dealiasKeepAnnots match
        case AnnotatedType(u, a) => metas(u) ++ (if a.symbol.owner == defn.GetterMetaAnnot.owner then a.symbol.asClass :: Nil else Nil)
        case _ => Nil
      t match { case Apply(Select(New(tpt), _), _) => metas(tpt.tpe); case _ => Nil }
    private def on(metas: List[ClassSymbol], c: Symbol, args: List[Tree], span: util.Spans.Span): Annotation =
      val tpt = metas.foldLeft(ref(c.typeRef): Tree)((t, m) => Annotated(t, New(m.typeRef, Nil)))
      Annotation(New(tpt).select(c.primaryConstructor.asTerm).appliedToTermArgs(args).withSpan(span))
    def traverse(t: Tree)(using Context): Unit =
      t match
        case d: ValDef if nodes.isEntityOrEvent(d.symbol.maybeOwner) =>
          val s = d.symbol; val isStored = nodes.isStoredVal(s); val getter = List(defn.GetterMetaAnnot)
          // The schema of an event reads its fields. @node must not reach a field, or reading it would count as calling a node.
          val both = defn.FieldMetaAnnot :: getter
          s.annotations.foreach { a =>
            val metas = if a.symbol == stored then both else if a.symbol.owner == stored.owner then getter else if isInternal(a.symbol) then aliasMetas(a.tree) else Nil
            if metas.nonEmpty && a.tree.isInstanceOf[Apply] then { s.removeAnnotation(a.symbol); s.addAnnotation(on(metas, a.symbol, a.arguments, a.tree.span)) } }
          // An argument of a Java annotation that is left out is written as an underscore.
          if isStored && !s.hasAnnotation(stored) then s.addAnnotation(on(both, stored, stored.primaryConstructor.info.firstParamTypes.map(Underscore(_)), d.span))
          if isStored || isNode(s) then s.addAnnotation(on(getter, accessor, Nil, d.span))
        case _ => ()
      traverseChildren(t)

  private class Checker(using Context) extends TreeTraverser:
    override def traverse(tree: Tree)(using Context): Unit = tree match
      case td @ TypeDef(_, t: Template) =>
        val cls = td.symbol.asClass
        checkClass(cls, t, td)
        if cls.is(ModuleClass) && td.span.isSourceDerived && !cls.derivesFrom(requiredClass("scala.DelayedInit")) then checkInitializer(t)
        traverse(t.constr)
        // The parents are constructor calls, which the rule against `new` is not about.
        for p <- t.parents do p.foreachSubTree { case Apply(_, as) => as.foreach(traverse); case _ => () }
        traverse(t.body)
      case d: ValOrDefDef => checkMember(d); checkQueried(d); traverseChildren(d)
      case Apply(Select(New(tpt), nme.CONSTRUCTOR), _) if !tree.span.isZeroExtent && isEntityOrEvent(tpt.tpe.classSymbol) =>
        val s = tpt.tpe.classSymbol
        alarm(if isEntity(s) then NEW_ENTITY(s"${s.name}.uniqueInstance") else NEW_EVENT(s"${s.name}.uniqueInstance"), tree.srcPos)
        traverseChildren(tree)
      case Apply(fun, arg :: _) =>
        if isTweakOperator(fun.symbol) then checkTweak(arg)
        traverseChildren(tree)
      case _ => traverseChildren(tree)

    /** An object is created once in a process, so a value that its initializer takes from a node would outlive the scenario and the environment. */
    private def checkInitializer(t: Template): Unit =
      def immediate(warn: Tree => Unit) = new TreeTraverser:
        def traverse(tree: Tree)(using Context) = tree match
          case _: DefDef | _: TypeDef | closureDef(_) => ()
          case t: Select if isNode(t.symbol) => warn(t); traverseChildren(t)
          case t: Ident if isNode(t.symbol) => warn(t)
          case Apply(f, args) => f.tpe.widen match
            case mt: MethodType if mt.paramInfos.length == args.length =>
              args.lazyZip(mt.paramNames).lazyZip(mt.paramInfos).foreach((a, n, p) => if !p.isInstanceOf[ExprType] && !isLifted(f.symbol, n) then traverse(a)); traverse(f)
            case _ => traverseChildren(tree)
          case _ => traverseChildren(tree)
      val body = immediate(t => alarm(CALL_ON_GRAPH_IN_CTOR(t.show), t.srcPos))
      t.body.foreach(body.traverse)
      val parents = immediate(t => alarm(CALL_ON_GRAPH_IN_CTOR_SUPER(t.show), t.srcPos))
      for p <- t.parents if p.isTerm do parents.traverse(p)

    private def isTweakOperator(m: Symbol) =
      m.is(Method) && m.annotations.exists(_.symbol.fullName.toString == "optimus.platform.annotations.nodeLift") && m.name.toString.startsWith("value2TweakTarget")
    private def checkTweak(target: Tree): Unit =
      val s = target match { case Apply(f, _) => methPart(f).symbol; case t => methPart(t).symbol }
      if s.exists && s.maybeOwner.isClass && isEntity(s.owner) && !isTweakable(s) then alarm(LIFT_NONTWEAK(s.showLocated), target.srcPos)

    // Classes ---------------------------------------------------------------------------------------------------------------------------------

    private def checkClass(cls: ClassSymbol, t: Template, td: TypeDef): Unit =
      val pos = td.namePos
      if cls.isAnonymousClass || !td.span.isSourceDerived then ()
      else if isEntity(cls) && !has(cls, "entity") || isEvent(cls) && !has(cls, "event") then
        alarm(NONSTORABLE_EXTEND_STORABLE(cls.show, kind(cls), kind(cls), cls.name, false), pos)
      else if has(cls, "soapobject") && !has(cls, "entity") then alarm(SOAP_OBJ_MUST_ENTITY(), pos)
      else if isEntityOrEvent(cls) then
        if cls.derivesFrom(requiredClass("scala.DelayedInit")) then alarm(STORABLE_WITH_DELAYED_INIT(kind(cls)), pos)
        checkParents(cls, pos)
        checkProjected(cls, pos)
        if isEntity(cls) && !cls.is(ModuleClass) then checkTextSearch(cls, pos)
        else if has(cls, "fullTextSearch") then alarm(FULLTEXTSEARCH_INVALID_USAGE("cannot be used with @event"), pos)
        if isEntity(cls) then
          if has(cls, "embeddable") && !cls.is(ModuleClass) then alarm(ENTITY_WITH_EMBEDDABLE(), pos)
          if cls.is(ModuleClass) && has(cls, "stored") then alarm(ENTITY_OBJECT_WITH_STORED(cls.sourceModule.fullName), pos)
          if cls.is(ModuleClass) && flag(cls, "stored", "monoTemporal") then alarm(INVALID_MONOTEMPORAL_OBJECT(), pos)
          if has(cls, "stored") then checkTemporal(cls, pos)
          if value(cls, "entity", "schemaVersion").exists { case v: Int => v > 0; case _ => false } then checkNoInitializers(cls, pos)
        else if flag(cls, "event", "contained") && cls.info.decls.exists(isKeyed) then alarm(CONTAINED_EVENT_WITH_KEY_INDEX(), pos)
        checkKeysAndStoredVals(cls, t)
        checkShadowedKeys(cls, pos)
        if cls.derivesFrom(inlineEntity) && cls.baseClasses.exists(b => isEntity(b) && b.info.decls.exists(isKeyed)) then alarm(INLINE_ENTITY_WITH_INDEX_KEY(), pos)
      else if isEmbeddable(cls) || has(cls, "stable") then checkEmbeddable(cls, pos)
      else for p <- cls.baseClasses.tail.find(isEmbeddable) do alarm(EMBEDDABLE_SUBTYPE(cls.show, p.show), pos)
      if has(cls, "upcastingTarget") && (!isEntityOrEvent(cls) || cls.isOneOf(Trait | Abstract)) then alarm(UPCAST_WITH_WRONG_TYPE(), pos)

    private def checkParents(cls: ClassSymbol, pos: SrcPos): Unit =
      val parents = cls.info.parents.map(_.classSymbol).filter(p => p != defn.ObjectClass && p != entityCls && p != eventCls && p != inlineEntity)
      for p <- parents if p.isClass do
        if isEntity(cls) && has(cls, "stored") && !cls.is(ModuleClass) && isEntity(p) && !has(p, "stored") && !has(p, "inline") then alarm(TRANSIENT_INHERIT(cls.show, p.show), pos)
        if has(p, "embeddable") then alarm(ENTITY_EXTEND_EMBEDDABLE(cls.show, p.show), pos)
        else if p.is(Case) then alarm(ENTITY_EXTEND_CASE(cls.show, p.show), pos)
        if isEntity(cls) && !isEntity(p) then
          if !p.is(Trait) then alarm(ENTITY_EXTEND_NONENTITY(cls.name, p.show), pos)
          val impls = p.asClass.baseClasses.filterNot(isPlatform).flatMap(_.info.decls.toList).filter(m => m.isTerm && !m.is(Deferred) && !m.isConstructor && !m.name.is(NameKinds.DefaultGetterName))
          def names(ms: Seq[Symbol]) = ms.map(_.name).mkString(", ")
          if cls.is(ModuleClass) then { if impls.nonEmpty then alarm(ENTITY_OBJECT_EXTEND_NONENTITY_STRONG(cls.sourceModule.name, p.show, names(impls)), pos) }
          else if has(cls, "stored") then { if impls.nonEmpty then alarm(ENTITY_STORED_EXTENDS_NONENTITY_STRONG(cls.name, p.show, names(impls)), pos) }
          else if impls.exists(!_.is(Method)) then alarm(ENTITY_EXTEND_NONENTITY_STRONG(cls.name, p.show, names(impls.filter(!_.is(Method)))), pos)
        if isEvent(cls) then
          val impls = p.info.decls.toList.filter(m => m.isTerm && !m.isOneOf(Deferred | Synthetic) && !m.isConstructor && !m.name.is(NameKinds.DefaultGetterName))
          if !isEvent(p) && impls.nonEmpty then alarm(EVENT_EXTEND_NONEVENT(cls.name, p.show, impls.map(_.name).mkString(", ")), pos)
          else if flag(cls, "event", "contained") && flag(p, "event", "contained") then alarm(CONTAINED_EVENT_EXTEND_CONTAINED_EVENT(cls.name, p.show, impls.map(_.name).mkString(", ")), pos)

    private def isPlatform(s: Symbol) = s == defn.ObjectClass || s == defn.AnyClass || s == defn.MatchableClass || s == entityCls || s == eventCls ||
      Set("optimus.platform.storable.Storable", "optimus.platform.storable.EmbeddableCompanionBase", "optimus.platform.storable.EmbeddableTraitCompanionBase",
        "optimus.platform.storable.EntityCompanionBase", "optimus.platform.storable.KeyedEntityCompanionBase").contains(s.fullName.toString)

    private def checkTemporal(cls: ClassSymbol, pos: SrcPos): Unit =
      val bases = cls.baseClasses.filter(isStoredEntity)
      if !flag(cls, "stored", "monoTemporal") then
        val mono = bases.filter(flag(_, "stored", "monoTemporal"))
        if mono.nonEmpty then alarm(INVALID_BITEMPORAL_INHERIT_MONOTEMPORAL(mono.map(_.fullName.toString).sorted.mkString(", ")), pos)
      else for b <- bases if !flag(b, "stored", "monoTemporal") do
        val unique = b.info.decls.toList.filter(flag(_, "indexed", "unique"))
        if unique.nonEmpty then alarm(INVALID_MONOTEMPORAL_INHERIT_BITEMPORAL_WITH_UNIQUE_INDEX(unique.map(_.name).mkString("'", "', '", "'"), b.fullName), pos)

    /** A key has one definition, or the entity would be stored under one and looked up by the other. */
    private def checkShadowedKeys(cls: ClassSymbol, pos: SrcPos): Unit =
      val keys = cls.baseClasses.filter(isEntityOrEvent).flatMap(_.info.decls.toList.filter(isKeyed))
      for (name, ks) <- keys.groupBy(_.name).toList.sortBy(_._1.toString) if ks.filter(k => isVal(k) || !k.is(Deferred)).sizeIs > 1 do
        alarm(KEY_SHADOWED(cls.name, s"field $name has conflicting definitions from ${ks.map(_.owner.name).mkString("(", ", ", ")")}"), pos)

    /** Which vals are @projected has to agree with what the class says. */
    private def checkProjected(cls: ClassSymbol, pos: SrcPos): Unit =
      val annot = if isEvent(cls) then "event" else if isEntity(cls) then "stored" else "embeddable"
      val projected = flag(cls, annot, "projected")
      val members = cls.info.decls.toList.filter(s => has(s, "projected") && !s.is(Synthetic))
      if projected then
        if isEvent(cls) && !cls.is(Final) then alarm(PROJECTED_NOTFINAL_EVENT(), pos)
        if isEntity(cls) && cls.is(Abstract) && !cls.is(Trait) then alarm(PROJECTED_INVALID_ENTITY(), pos)
        if isEmbeddable(cls) && !cls.isAllOf(Final | Case) then alarm(PROJECTED_INVALID_EMBEDDABLE(), pos)
        if isEntity(cls) && value(cls, "entity", "schemaVersion").exists(_ != 0) then alarm(PROJECTED_SLOT_MISSMATCH(), pos)
        if isEmbeddable(cls) && !cls.is(Trait) && cls.primaryConstructor.paramSymss.flatten.forall(!_.isTerm) then alarm(PROJECTED_FIELD_MISSING(), pos)
        if members.isEmpty && !isEmbeddable(cls) then alarm(PROJECTED_ANNOTATION_MISSING(), pos)
      else if members.nonEmpty then alarm(PROJECTED_NOTSET(), pos)
      members.foreach(checkProjectedType)
      if isEmbeddable(cls) then for m <- members if !m.is(ParamAccessor) && !m.is(Method) do alarm(PROJECTED_NONCTOR_PROPERTY(), m.srcPos)
      if isEntity(cls) then for m <- members if isVal(m) && !has(cls, "stored") && !has(m, "stored") && !isKeyed(m) do alarm(PROJECTED_NONSTORED_PROPERTY(), m.srcPos)

    private def checkQueried(d: ValOrDefDef): Unit =
      val s = d.symbol; val o = s.maybeOwner
      if o.isClass && !s.is(Synthetic) then
        if has(s, "fullTextSearch") then checkSearched(s)
        if has(s, "projected") then
          if o.is(ModuleClass) || !isEntityOrEvent(o) && !isEmbeddable(o) then alarm(PROJECTED_INVALID_CLASS(), d.namePos)
          else d match { case d: DefDef => checkProjectedDef(d); case _ => () }
    private def isNestedOption(tp: Type): Boolean =
      def option(t: Type) = t.classSymbol == defn.OptionClass || t.classSymbol.fullName.toString == "optimus.platform.storable.Knowable" || t.derivesFrom(defn.OptionClass)
      option(tp) && tp.argInfos.headOption.exists(option)
    private lazy val columnTypes: Set[Symbol] =
      Set[Symbol](defn.DoubleClass, defn.FloatClass, defn.IntClass, defn.ShortClass, defn.LongClass, defn.BooleanClass, defn.StringClass, requiredClass("scala.math.BigDecimal")) ++
        List("ZonedDateTime", "LocalDate", "ZoneId", "Period", "Instant", "Duration", "YearMonth").map(n => requiredClass("java.time." + n))
    private def canIndex(tp: Type): Boolean =
      if tp.derivesFrom(defn.OptionClass) then canIndex(tp.argInfos.head.dealias)
      else if tp.derivesFrom(requiredClass("scala.collection.Map")) then false
      else if tp.baseClasses.exists(_.fullName.toString == "optimus.platform.ImmutableArray") && tp.argInfos.forall(_.classSymbol == defn.ByteClass) then true
      else if tp.derivesFrom(requiredClass("scala.collection.Iterable")) then tp.argInfos.forall(a => columnTypes(a.dealias.classSymbol) || isEntity(a.classSymbol))
      else true
    /** The store turns projected values into columns, and can't do so for every type. */
    private def checkProjectedType(m: Symbol): Unit =
      val tp = m.info.finalResultType.widenExpr.dealias
      if isNestedOption(tp) || isKeyed(m) && defn.isTupleNType(tp) && tp.argInfos.exists(isNestedOption) then alarm(PROJECTED_FIELD_UNSUPPORTED(), m.srcPos)
      else if flag(m, "projected", "indexed") && (flag(m, "stored", "childToParent") || !canIndex(tp)) then alarm(PROJECTED_INDEXED_UNSUPPORTED_PROPERTY(), m.srcPos)

    private def isStoredStep(s: Symbol) = isVal(s) || s.isAllOf(StableMethod)
    /** A projected def names a stored value inside an embeddable, or is a key made of vals. */
    private def checkProjectedDef(d: DefDef): Unit =
      def isOwn(t: Tree): Boolean = t match { case _: This | _: Super => true; case _ => false }
      def isPath(t: Tree): Boolean = t match
        case Ident(_) => isStoredStep(t.symbol) && t.symbol.maybeOwner.isClass
        case Select(q, _) => isStoredStep(t.symbol) && (isOwn(q) || isEmbeddable(q.tpe.widen.classSymbol) && isPath(q))
        case _ => false
      def root(t: Tree): Symbol = t match { case Select(q, _) if !isOwn(q) => root(q); case _ => t.symbol }
      d.rhs match
        case t @ Select(q, _) if !isOwn(q) =>
          if !isPath(t) then alarm(PROJECTED_DEF_INVALID_RHS(), d.namePos)
          else if !t.symbol.is(ParamAccessor) && !isEntityOrEvent(t.symbol.owner) then alarm(PROJECTED_DEF_MUST_REFER_CTOR_PARAM(), d.namePos)
          else if isTweakable(root(t)) then alarm(PROJECTED_DEF_MUST_REFER_NONTWEAKABLE(), d.namePos)
        case Apply(_, args) if isKeyed(d.symbol) => for a <- args do a match
          case Ident(_) | Select(_: This | _: Super, _) =>
          case _ => alarm(PROJECTED_DEF_INVALID_RHS(), a.srcPos)
        case _ => ()

    /** Text search works on whole entities, on text and numbers. */
    private def checkTextSearch(cls: ClassSymbol, pos: SrcPos): Unit =
      def wrong(at: SrcPos, why: String) = alarm(FULLTEXTSEARCH_INVALID_USAGE(why), at)
      val searchable = flag(cls, "stored", "fullTextSearch")
      if searchable && !has(cls, "stored") then wrong(pos, "Are you missing @entity @stored(fullTextSearch=true) on the class?")
      if searchable && cls.is(Abstract) && !cls.is(Trait) then wrong(pos, "can only be used with a concrete class or a trait")
      val members = cls.info.decls.toList.filter(s => s.isTerm && !s.is(Synthetic))
      val searched = members.filter(has(_, "fullTextSearch"))
      if searchable then
        for m <- searched if !isVal(m) && !cls.isOneOf(Abstract | Trait) do wrong(pos, "def is not currently supported, please use val only")
        for m <- searched if has(m, "indexed") do wrong(pos, "do not use @indexed on the same field")
        for m <- members if has(m, "projected") do wrong(pos, "do not use @projected on any fields")
      if searched.isEmpty == searchable then wrong(pos, "if @entity @stored(fullTextSearch=true) defined, there must be at least one @fullTextSearch property (vv)")

    private def checkSearched(m: Symbol): Unit =
      def wrong(why: String) = alarm(FULLTEXTSEARCH_INVALID_USAGE(why), m.srcPos)
      val types = columnTypes.filter(c => c != defn.BooleanClass && (!c.fullName.toString.startsWith("java.time.") || c.name.toString == "ZonedDateTime"))
      def values(tp: Type): Type = if tp.derivesFrom(defn.ArrayClass) || tp.derivesFrom(requiredClass("scala.collection.Iterable")) then tp.argInfos.head.dealias else tp
      val tp = m.info.finalResultType.widenExpr.dealias
      if isNestedOption(tp) then wrong("fields can't be nested Option/Knowable type(e.g. Option[Option[_]] or Knowable[Option[_]])")
      else if !types(values(if tp.derivesFrom(defn.OptionClass) then tp.argInfos.head.dealias else tp).classSymbol) then
        wrong("Only (Option of) String/String collections/ZonedDateTime supported currently")
      if !(m.owner.isClass && !m.owner.is(ModuleClass) && isEntityOrEvent(m.owner)) then wrong("cannot be used with @event")

    /** An entity with a schema version gets the values of new fields from a transformer, not from foo$init. */
    private def checkNoInitializers(cls: ClassSymbol, pos: SrcPos): Unit =
      for b <- cls.baseClasses; m <- b.info.decls.toList if m.name.toString.endsWith("$init") do
        alarm(USE_TRANSFORMER(b.name, m.name.toString.stripSuffix("$init"), ""), pos)

    private def checkKeysAndStoredVals(cls: ClassSymbol, t: Template): Unit =
      for d <- t.body do d match
        case d: ValOrDefDef if d.span.isSourceDerived =>
          val s = d.symbol
          if has(s, "key") then
            for k <- cls.info.parents.flatMap(_.classSymbol.info.decls.toList).find(has(_, "key")) do alarm(ENTITY_WITH_MULTI_DEFAULT_KEY(k.name, k.owner.name), d.namePos)
          if isVal(s) && has(cls, "stored") || isEvent(cls) then
            if isVal(s) && !s.is(Lazy) && s.hasAnnotation(defn.TransientAnnot) then alarm(STORED_HAS_TRANSIENT_VAL(), d.namePos)
            if isVal(s) && !s.isAllOf(PrivateLocal) then
              val hidden = cls.baseClasses.tail.flatMap(b => b.info.decl(s.name).alternatives.map(_.symbol)).find(o => isVal(o) && o.is(Private) && !o.isAllOf(PrivateLocal))
              if hidden.isDefined && isEntityOrEvent(hidden.get.owner) then alarm(IMPLICIT_OVERRIDE_ERROR(s.name), d.namePos)
              if isKeyed(s) then for o <- cls.baseClasses.tail.find(b => isEntityOrEvent(b) && isVal(b.info.decl(s.name).symbol)) do
                alarm(INDEX_ADDED_TO_EXISTING_STORED_VAL(s.name, o.name), d.namePos)
        // The statements run when an entity is created, but not when it is loaded.
        case e: Tree if e.isTerm && (has(cls, "stored") || isEvent(cls)) && !cls.is(Trait) =>
          val called = methPart(e).symbol.name.toString
          if called != "require" && called != "assert" then alarm(INVALID_CONSTRUCTOR_STATEMENT(), e.srcPos)
        case _ => ()

    private def checkEmbeddable(cls: ClassSymbol, pos: SrcPos): Unit =
      checkProjected(cls, pos)
      if !cls.isOneOf(Trait | Abstract) then checkInheritedVals(cls, pos)
      val companion = cls.companionModule
      val hasDefault = getClassIfDefined("optimus.platform.storable.HasDefaultUnpickleableValue")
      if companion.exists && hasDefault.exists && cls.isOneOf(Trait | Abstract) && companion.moduleClass.derivesFrom(hasDefault) then
        val of = companion.moduleClass.thisType.baseType(hasDefault).argInfos.head
        if of.classSymbol != cls then alarm(EMBEDDABLE_HAS_DEFAULT_UNPICKLEABLE_VALUE(), pos)
      if cls.is(Case) && !cls.is(ModuleClass) then
        val stable = has(cls, "stable")
        val embeddable = isEmbeddable(cls)
        val params = cls.primaryConstructor.info.stripPoly.paramNamess.headOption.getOrElse(Nil).map(n => cls.info.decl(n).symbol)
        val outside = params.filter(has(_, "notPartOfIdentity"))
        if embeddable && !stable && outside.nonEmpty then alarm(EMBBEDDABLE_WITH_IGNORED(), pos)
        if stable && params.size == outside.size then alarm(STABLE_WITHOUT_PARAMS(), pos)
        for n <- List(nme.equals_, nme.hashCode_) do
          val own = cls.info.decl(n).alternatives.map(_.symbol).find(m => m.allOverriddenSymbols.exists(_.owner == defn.AnyClass) && !m.is(Synthetic))
          val base = cls.baseClasses.tail.find(b => b != defn.ObjectClass && b != defn.AnyClass && b.info.decl(n).alternatives.exists(d =>
            !d.symbol.isOneOf(Deferred | Synthetic) && d.symbol.allOverriddenSymbols.exists(_.owner == defn.AnyClass)))
          if own.isDefined then
            if stable then alarm(NO_CUSTOM_METHOD_IN_STABLE_CASE_CLASS(n), pos)
            if embeddable then alarm(NO_CUSTOM_METHOD_IN_EMBEDDABLE_CASE_CLASS(n), pos)
          // A case class that inherits one of these gets none of its own.
          else for b <- base do
            if stable then alarm(NO_METHOD_IN_STABLE_CASE_CLASS(n), pos)
            else if b.fullName.toString != "scala.Enumeration.Value" then alarm(NO_METHOD_IN_EMBEDDABLE_CASE_CLASS(n), pos)
            if !stable && n == nme.equals_ && !isEmbeddable(b) && b.fullName.toString != "scala.Enumeration.Value" then alarm(EMBEDDABLE_WITH_UNSTABLE_EQUALS(b.show, cls.show), pos)
        if !cls.is(Final) && !(cls.is(Sealed) && cls.children.isEmpty) then
          if embeddable then alarm(EMBEDDABLE_CASE_CLASS_NOT_FINAL(), pos)
          if stable then alarm(STABLE_CASE_CLASS_NOT_FINAL(), pos)
        val outer = cls.ownersIterator.drop(1).find(o => !o.isOneOf(Module | ModuleClass | Package)).filterNot(_ == NoSymbol)
        for o <- outer do
          if embeddable then alarm(EMBEDDABLE_CASE_CLASS_HAS_OUTER(o.fullName), pos)
          if stable then alarm(STABLE_CASE_CLASS_HAS_OUTER(o.fullName), pos)

    /** Only the constructor parameters of an embeddable are stored, so a val that it inherits would be lost. */
    private def checkInheritedVals(cls: ClassSymbol, pos: SrcPos): Unit =
      val params = cls.primaryConstructor.info.stripPoly.paramNamess.headOption.getOrElse(Nil).map(_.toString).toSet
      val allowed = Set("java.lang.Object", "scala.Any", "scala.Matchable", "scala.Product", "scala.Equals", "java.io.Serializable", "scala.Enumeration", "scala.Enumeration.Value", "scala.Enumeration.Val")
      for
        b <- cls.baseClasses.tail if !b.is(ModuleClass) && !allowed(b.fullName.toString)
        v <- b.info.decls.toList if v.isTerm && !v.isOneOf(Method | Module | Synthetic) && (v.is(Mutable) || !cls.is(ModuleClass) && !v.is(Private))
        if !(v.is(Lazy) && v.hasAnnotation(defn.TransientAnnot)) && !params(v.name.toString)
      do alarm(EMBEDDABLE_INHERITED_VAL_OR_VAL(v.name, b.name), pos)

    // Members ---------------------------------------------------------------------------------------------------------------------------------

    private def checkMember(d: ValOrDefDef): Unit =
      val s = d.symbol
      val pos = d.namePos
      if !d.span.isSourceDerived || s.is(Synthetic) || s.is(Param) || s.name.is(NameKinds.DefaultGetterName) then ()
      else
        if has(s, "entity") then alarm(ENTITY_WITH_WRONG_TYPE(), pos)
        if has(s, "event") then alarm(EVENT_WITH_WRONG_TYPE(), pos)
        if has(s, "embeddable") then alarm(EMBEDDABLE_WITH_WRONG_TYPE(), pos)
        if s.is(Method) && s.owner.isTerm && isNode(s) then alarm(if has(s, "node") then LOCAL_NODE() else LOCAL_ASYNC(), pos)
        if s.owner.isClass && !s.isConstructor then
          val owner = s.owner.asClass
          if has(s, "stored") && isVal(s) && !isStoredEntity(owner) && !isEvent(owner) then alarm(STORED_MEMBER_ON_NON_STORED_OWNER(), pos)
          if isNode(s) && (owner.isValueClass || owner.is(Trait) && owner.info.parents.head.classSymbol == defn.AnyClass) then alarm(NOT_SUPPORTED_NODE(), pos)
          if isKeyed(s) then checkKeyed(d)
          else if s.is(Method) && s.allOverriddenSymbols.exists(isKeyed) then checkOverridingKey(d)
          if isNode(s) then checkNode(d)
          if has(s, "elevated") then
            if has(owner, "embeddable") then alarm(ELEVATED_WITH_WRONG_ANNOTATION("embeddable"), pos)
            if has(s, "entersGraph") then alarm(ELEVATED_WITH_WRONG_ANNOTATION("entersGraph"), pos)
          if has(s, "soapmethod") && !has(s, "handle") then alarm(SOAP_MUST_BE_HANDLE(), pos)
          if s.is(Method) && has(s, "job") then d match
            case DefDef(_, List(List(p: ValDef)), _, _) if isStoredEntity(p.tpt.tpe.classSymbol) => ()
            case _ => alarm(JOB_SINGLEPARAM_NONSTOREDENTITY(), pos)
          if has(s, "reified") then checkReified(d, owner)
          checkCreator(d, owner)
          checkOverrides(d)

    private def checkNode(d: ValOrDefDef): Unit =
      val s = d.symbol
      val pos = d.namePos
      val tailrec = ann(s, "scala.annotation.tailrec").isDefined
      if has(s, "node") then
        for a <- List("impure", "async", "elevated") if has(s, a) do alarm(NODE_WITH_WRONG_ANNO(a), pos)
        if s.is(Method) && has(s, "projected") then alarm(NODE_WITH_WRONG_ANNO("projected"), pos)
        if tailrec then alarm(NODE_WITH_WRONG_ANNO("tailrec"), pos)
        if s.info.stripPoly.paramInfoss.flatten.exists(_.derivesFrom(defn.ArrayClass)) then alarm(MUTABLE_NODE_PARAMS(), pos)
        if s.info.finalResultType.widenExpr.derivesFrom(defn.ArrayClass) then alarm(MUTABLE_NODE_RETTYPES(), pos)
        if s.is(Method) && isEntity(s.owner) then
          for o <- s.owner.info.decls.lookupAll(s.name).find(o => o != s && has(o, "node") && o.span.exists && o.span.start < s.span.start) do
            alarm(NODE_OVERLOAD_ERROR(o.srcPos.line + 1), pos)
      def exposes(m: Symbol) = flag(m, "node", "exposeArgTypes") || flag(m, "async", "exposeArgTypes")
      if exposes(s) && !(has(s, "node") && isEntity(s.owner)) then
        for o <- s.owner.info.member(s.name).alternatives.map(_.symbol).find(o => o != s && exposes(o) && o.span.exists && o.span.start < s.span.start) do
          alarm(CREATE_NODE_TRAIT_OVERLOAD_ERROR(o.srcPos.line + 1), pos)
      if !has(s, "node") && tailrec then alarm(ASYNC_WITH_WRONG_ANNOTATION("tailrec"), pos)
      if isTweakable(s) then
        // A tweak sets the value through a reference of a supertype, which would accept any value of the wider type.
        val covariant = new TypeAccumulator[Option[Symbol]]:
          def apply(found: Option[Symbol], t: Type) = t match
            case _ if found.isDefined => found
            case t: TypeRef if t.symbol.is(TypeParam) && t.symbol.owner.isClass && t.symbol.is(Covariant) => Option.when(variance > 0)(t.symbol)
            case _ => foldOver(found, t)
        for p <- covariant(None, s.info.finalResultType.widenExpr) do alarm(TWEAKNODE_WITH_COVARIANT_TYPE(s.info.finalResultType.widenExpr.show, p.name), pos)

    private def checkReified(d: ValOrDefDef, owner: ClassSymbol): Unit =
      val s = d.symbol
      if !s.is(Method) || !s.isOneOf(Final) && !owner.is(Final) || owner.is(ModuleClass) || !isEntityOrEvent(owner) && !isEmbeddable(owner) then alarm(REIFIED_INVALID_CLASS(), d.namePos)
      if d.rhs.existsSubTree(t => t.symbol.exists && has(t.symbol, "reified")) then alarm(REIFIED_REF_REIFIED(), d.namePos)
      if isTweakable(s) then alarm(REIFIED_WITH_TWEAKABLE(), d.namePos)

    /** apply and uniqueInstance both create an entity, one of them without looking for an equal one, so neither may stand in for the other. */
    private def checkCreator(d: ValOrDefDef, owner: ClassSymbol): Unit =
      val name = d.name.toString
      if (name == "apply" || name == "uniqueInstance") && owner.is(ModuleClass) && owner.companionClass.exists && isEntity(owner.companionClass) then
        val other = if name == "apply" then "uniqueInstance" else "apply"
        val bad = owner.info.member(other.toTermName).alternatives.map(_.symbol)
        if d.rhs.existsSubTree { case t: RefTree => bad.contains(t.symbol); case _ => false } then
          alarm(USER_BAD_ENTITY_CREATER(owner.sourceModule.name, name, owner.sourceModule.name, other), d.namePos)

    private def isEmbeddableType(tp: Type) = isEmbeddable(tp.classSymbol)
    /** this.a.b.c, where a and b are embeddable. */
    private def isPath(t: Tree, from: Tree => Boolean): Boolean = t match
      case t: RefTree if !t.symbol.is(Param) && isVal(t.symbol) => t match
        case Select(q, _) => from(q) || isEmbeddableType(q.tpe.widen) && isPath(q, from)
        case _: Ident => t.symbol.maybeOwner.isClass
      case _ => false
    private def isOwn(t: Tree): Boolean = t match { case _: This | _: Super => true; case _ => false }

    private def checkKeyed(d: ValOrDefDef): Unit =
      val s = d.symbol
      val tp = s.info.finalResultType.widenExpr
      if has(s, "indexed") && isCollection(tp) && tp.argInfos.exists(a => isCollection(a.hiBound)) then alarm(INDEX_ON_NESTED_COLLECTION(), d.namePos)
      if flag(s, "indexed", "unique") && isCollection(tp) then alarm(NO_UNIQUE_INDEXED_COLLECTION(s.name), d.namePos)
      if s.is(Method) then stripBlock(d.rhs) match
        case Apply(f, args) if f.symbol.maybeOwner.companionClass.exists && defn.isTupleClass(f.symbol.owner.companionClass) =>
          for a <- args do a match
            case a: RefTree if a.symbol.maybeOwner.isClass => if !isStable(a.symbol) then alarm(KEY_INDEX_MUST_STABLE2(), a.srcPos)
            case _ => ()
        case Apply(TypeApply(Select(q, n), _), closureDef(f) :: Nil) if n.toString == "map" => checkMapped(d, q, f)
        case Apply(Apply(TypeApply(Select(q, n), _), closureDef(f) :: Nil), _) if n.toString == "map" => checkMapped(d, q, f)
        case t if t.isEmpty || !t.isInstanceOf[RefTree | Literal] => if !t.isEmpty then alarm(CANT_GENERATE_INDEX2(d.rhs.show), d.namePos)
        case t: RefTree if !isPath(t, isOwn) && !(isOwnMember(t) && isStable(t.symbol)) => alarm(INDEX_MUST_EMBEDDABLE_PATH(), d.namePos)
        case _ => ()
    /** The value of a key or index that a subclass overrides without the annotation. */
    private def checkOverridingKey(d: ValOrDefDef): Unit = stripBlock(d.rhs) match
      case t: Select if !isPath(t, isOwn) => alarm(INDEX_MUST_EMBEDDABLE_PATH(), d.namePos)
      case t: Select if !t.symbol.is(ParamAccessor) && !isEntityOrEvent(t.symbol.owner) => alarm(INDEX_MUST_REFER_CTOR_PARAM(), d.namePos)
      case _ => ()
    private def stripBlock(t: Tree): Tree = t match { case Block(Nil, e) => stripBlock(e); case Typed(e, _) => stripBlock(e); case Inlined(_, Nil, e) => stripBlock(e); case _ => t }
    private def isOwnMember(t: Tree) = t match { case Select(q, _) => isOwn(q); case _: Ident => true; case _ => false }
    private def checkMapped(d: ValOrDefDef, coll: Tree, f: DefDef): Unit =
      val p = f.termParamss.flatten.head
      val body = stripBlock(f.rhs)
      val elem = coll.tpe.widen.argInfos.headOption.fold(NoType: Type)(_.hiBound)
      if !(isEmbeddableType(elem) && isEntity(body.tpe.widen.classSymbol) && isPath(body, _.symbol == p.symbol)) then alarm(INDEX_SEQ_DEF_MAP_ON_ENTITY(d.rhs.show), d.namePos)

    /** No tweak can change the value, not even one of a subclass that overrides the node. */
    private def isStable(s: Symbol): Boolean =
      if !has(s, "node") then isVal(s)
      else !isTweakable(s) && (s.is(Final) || s.owner.is(Final) || tweak(s).contains(false) ||
        s.owner.is(Sealed) && s.owner.children.forall { c =>
          val o = c.info.decl(s.name).symbol
          tweak(o).contains(false) || !isTweakable(o) && c.isOneOf(Sealed | Final) })

    private def checkOverrides(d: ValOrDefDef): Unit =
      val s = d.symbol
      val pos = d.namePos
      val parents = s.allOverriddenSymbols.toList
      def where(o: Symbol) = (o.owner.name, o.name)
      if parents.nonEmpty then
        if isNode(s) then
          if !has(s, "scenarioIndependent") then
            for o <- parents.find(has(_, "scenarioIndependent")) do alarm(NONSI_OVERRIDE_SI(o.owner.name, o.name), pos)
          // A caller that has the parent's type relies on whether the node can be tweaked.
          if !isTweakable(s) then for o <- parents.find(isTweakable) do
            alarm(if tweak(s).isDefined then NONTWEAK_OVERRIDE_TWEAK(o.owner.name, o.name) else DEFAULT_OVERRIDE_TWEAK(o.owner.name, o.name), pos)
          if !tweak(s).contains(false) then for o <- parents.find(tweak(_).contains(false)) do
            alarm(if isTweakable(s) then TWEAK_OVERRIDE_NONTWEAK(o.owner.name, o.name) else DEFAULT_OVERRIDE_NONTWEAK(o.owner.name, o.name), pos)
          if isTweakable(s) then for o <- parents.find(isTweakable) do
            val mine = s.info.finalResultType.widenExpr
            val theirs = s.owner.thisType.memberInfo(o).finalResultType.widenExpr
            if !(mine =:= theirs) && s.info.stripPoly.paramInfoss.isEmpty then alarm(ILLEGAL_COVARIANT_OVERRIDE(o.name, o.owner.name, theirs.show, mine.show), pos)
        if has(s, "async") && parents.exists(has(_, "node")) then alarm(ASYNC_OVERRIDE_NODE(), pos)
        if !has(s, "backed") && parents.exists(has(_, "backed")) then alarm(NONBACKED_OVERRIDE_BACKED(), pos)
        locally:
          def lost(a: String) = !has(s, a) && parents.exists(has(_, a))
          if !isNode(s) then for a <- List("node", "async") if lost(a) do alarm(LOSE_ANNO_WHEN_OVERRIDE(s.name, a, a), pos)
          if lost("givenRuntimeEnv") then alarm(LOSE_ANNO_WHEN_OVERRIDE(s.name, "givenRuntimeEnv", "givenRuntimeEnv"), pos)
          if lost("handle") then alarm(LOSE_ANNO_WHEN_OVERRIDE(s.name, "handle", "handle"), pos)
          if lost("entersGraph") && !parents.exists(isKeyed) then alarm(LOSE_ANNO_WHEN_OVERRIDE(s.name, "entersGraph", "entersGraph"), pos)
          // A caller that has the parent's type calls the node as a plain method, which blocks a thread.
          if has(s, "node") && !parents.exists(isNode) then alarm(ADD_ANNO_WHEN_OVERRIDE("node", s.name, "node"), pos)
          for a <- List("async", "impure", "handle") if has(s, a) && !parents.exists(has(_, a)) do alarm(ADD_ANNO_WHEN_OVERRIDE(a, s.name, a), pos)
          if has(s, "entersGraph") && !isKeyed(s) && !parents.exists(has(_, "entersGraph")) then alarm(ADD_ANNO_WHEN_OVERRIDE("entersGraph", s.name, "entersGraph"), pos)

  /** What code may call depends on where it is: nothing that a tweak can change in scenario-independent code and entity constructors, and no
   *  @impure method in a node whose result is cached. */
  private class ContextChecker(using Context) extends TreeTraverser:
    /** `outer` is set for the arguments of a function that calls its own function arguments, like `map`. */
    private case class Where(origin: Symbol, independent: Boolean, cached: Boolean, outer: Option[Where] = None)
    private val anywhere = Where(NoSymbol, false, false)
    private var where = anywhere
    private def in(w: Where)(op: => Unit): Unit = { val saved = where; where = w; try op finally where = saved }

    private def callsItsArguments(s: Symbol) = has(s, "scenarioIndependentTransparent") ||
      s.is(Method) && s.fullName.toString.startsWith("scala.collection.") && s.info.paramInfoss.flatten.exists { p =>
        val tp = p.widenExpr.repeatedToSingle; defn.isFunctionType(tp) || tp.isRef(defn.PartialFunctionClass) }

    private def checkUse(tree: Tree): Unit =
      val s = tree.symbol
      if where.independent && isNode(s) && !isIndependent(s) && !has(s, "scenarioIndependentTransparent") then
        if isTweakable(s) then alarm(TWEAK_IN_SI_CONTEXT(s.name, where.origin.name), tree.srcPos)
        if isTweakable(s) || !isVal(s) then alarm((if has(s, "node") then SI_CALL_NONSI else SI_CALL_NONSI_NOT_NODE)(s.name, where.origin.name), tree.srcPos)
      if where.cached then
        if has(s, "impure") then alarm(IMPURE_IN_NODE(s.name, where.origin.name), tree.srcPos)
        else if has(s, "aspirationallyimpure") then alarm(OptimusNonErrorMessages.IMPURE_IN_NODE(s.name, where.origin.name), tree.srcPos)

    override def traverse(tree: Tree)(using Context): Unit = tree match
      case td @ TypeDef(_, _: Template) if isEntity(td.symbol) || isEmbeddable(td.symbol) => in(Where(td.symbol, true, false))(traverseChildren(td))
      case td @ TypeDef(_, _: Template) if isEvent(td.symbol) => in(Where(td.symbol, false, false))(traverseChildren(td))
      case closureDef(d) => in(where.outer.getOrElse(anywhere))(traverse(d.rhs))
      case t: RefTree => if t.isTerm then checkUse(t); traverseChildren(t)
      case Apply(fun, args) =>
        val m = fun.symbol
        traverse(fun)
        if callsItsArguments(m) then in(where.copy(outer = Some(where.outer.getOrElse(where))))(args.foreach(traverse))
        else fun.tpe.widen match
          case mt: MethodType if mt.paramNames.length == args.length => mt.paramNames.lazyZip(mt.paramInfos).lazyZip(args).foreach { (n, tp, a) =>
            if tp.isInstanceOf[ExprType] || isLifted(m, n) then in(anywhere)(traverse(a)) else traverse(a) }
          case _ => args.foreach(traverse)
      case d: DefDef =>
        val s = d.symbol
        in(Where(s, false, false))(d.paramss.foreach(_.foreach(traverse)))
        in(Where(s, isIndependent(s) || s.isPrimaryConstructor && isEntity(s.owner), has(s, "node") && !has(s, "impure", "async", "elevated")))(traverse(d.rhs))
      case _ => traverseChildren(tree)

  /** An @exported node is called by name from another process, so it has to be easy to find there and take values that can be sent. */
  private class ExportChecker(topLevel: Boolean)(using Context) extends TreeTraverser:
    private def canSend(tp: Type) = tp.classSymbol.isPrimitiveValueClass || tp.derivesFrom(defn.JavaSerializableClass)
    private lazy val anyDepth = new ExportChecker(topLevel = false)

    private def checkExport(d: DefDef): Unit =
      val s = d.symbol; val pos = d.namePos; val name = s.name
      if !has(s, "node", "async") then alarm(EXPORT_NON_NODE_NON_ASYNC(name), pos)
      if s.isOneOf(Private | Protected) || s.privateWithin.exists then alarm(EXPORT_PRIVATE(name), pos)
      var reporters = 0
      for p <- d.termParamss.flatten do
        val isReporter = p.tpt.tpe.derivesFrom(requiredClass("optimus.interop.ProgressReporter"))
        if isReporter then reporters += 1
        if isReporter && reporters > 1 then alarm(EXPORT_DUPLICATE_PARAM(name, p.name), pos)
        if !isReporter && !canSend(p.tpt.tpe) then alarm(EXPORT_WRONG_PARAM(name, p.name, p.tpt.tpe.show), pos)
        if p.symbol.is(HasDefault) then alarm(EXPORT_DEFAULT_ARG(name, p.name), p.namePos)
      if !canSend(d.tpt.tpe) then alarm(EXPORT_WRONG_RETRUN_TYPE(name, d.tpt.tpe.show), pos)

    override def traverse(tree: Tree)(using Context): Unit = tree match
      case td @ TypeDef(_, t: Template) =>
        if has(td.symbol, "exported") then alarm(EXPORT_CLASSES(td.symbol.name.stripModuleClassSuffix), td.namePos)
        if topLevel && td.symbol.is(ModuleClass) then t.body.foreach {
          case d: DefDef => if has(d.symbol, "exported") then checkExport(d); anyDepth.traverse(d.rhs)
          case other => anyDepth.traverse(other) }
        else anyDepth.traverseChildren(td)
      case d: ValDef if has(d.symbol, "exported") && !d.symbol.is(Module) => alarm(EXPORT_VAL_VAR_PARAM(d.name), d.namePos); traverseChildren(d)
      case d: DefDef if has(d.symbol, "exported") => alarm(EXPORT_WRONG_LOCATION(d.name), d.namePos); traverseChildren(d)
      case _ => traverseChildren(tree)
