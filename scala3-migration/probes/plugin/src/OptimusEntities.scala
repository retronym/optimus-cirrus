package probe

import dotty.tools.dotc.*
import ast.tpd
import core.*, Contexts.*, Names.*, StdNames.*, Symbols.*, Types.*, Flags.*, Decorators.*, Constants.*
import Annotations.*, NameOps.*
import optimus.tools.scalacplugins.entity.reporter.OptimusErrors.*
import optimus.tools.scalacplugins.entity.reporter.OptimusNonErrorMessages.UNUSED_ALSO_SET
import Alarms.alarm

/** The members that Optimus core expects of an entity and its companion, beyond the nodes themselves. They are added after
 *  pickling, as on 2.13. Covers entity and event classes, and entity objects. */
class OptimusEntities(nodes: Nodes):
  import tpd.*, nodes.*

  private def entityImpl(using Context) = requiredClass("optimus.platform.storable.EntityImpl")
  private def entityCls(using Context) = requiredClass("optimus.platform.storable.Entity")
  private def entityInfo(using Context) = requiredClass("optimus.entity.EntityInfo")
  private def classEntityInfo(using Context) = requiredClass("optimus.entity.ClassEntityInfo")
  private def moduleEntityInfo(using Context) = requiredClass("optimus.entity.ModuleEntityInfo")
  private def isEntityObject(s: Symbol)(using Context) = s.is(ModuleClass) && isEntity(s)
  private def propertyInfo(using Context) = requiredClass("optimus.graph.PropertyInfo")

  private def eventImpl(using Context) = requiredClass("optimus.platform.BusinessEventImpl")
  private def eventInfo(using Context) = requiredClass("optimus.platform.storable.EventInfo")
  private def indexInfo(using Context) = requiredClass("optimus.entity.IndexInfo")
  private def baseClass(cls: Symbol)(using Context) = if isEvent(cls) then eventImpl else entityImpl
  /** The type of `info` in the companion of a class. */
  private def infoClass(cls: Symbol)(using Context) = if isEvent(cls) then eventInfo else classEntityInfo

  private def isCompanion(s: Symbol)(using Context) = s.is(ModuleClass) && isEntityOrEvent(s.companionClass)
  def applies(s: Symbol)(using Context): Boolean = isEntityOrEvent(s) || isCompanion(s)

  private def args(ci: ClassInfo)(using Context) = ci.decls.toList.filter(s => s.isTerm && s.is(ParamAccessor) && !s.is(Method))
  /** Whether instances of a class can differ in their arguments. The instance that an inner entity belongs to is one as well. */
  private def hasArgs(ci: ClassInfo, cls: Symbol)(using Context) =
    isEntity(cls) && !cls.isOneOf(Trait | Abstract) && (NestedInfos.isNested(cls) || !cls.is(ModuleClass) && args(ci).nonEmpty)
  private def needsBase(ci: ClassInfo, cls: Symbol)(using Context) =
    isEntityOrEvent(cls) && !cls.is(Trait) && ci.declaredParents.head.classSymbol == defn.ObjectClass

  def transformInfo(ci: ClassInfo, cls: Symbol)(using Context): ClassInfo =
    val ds = ci.decls.cloneScope
    def add(name: String, flags: FlagSet, tp: Type) =
      val s = newSymbol(cls, name.toTermName, flags | Synthetic, tp)
      ds.enter(s)
      s
    if isCompanion(cls) then add("info", Override, infoClass(cls.companionClass).typeRef).addAnnotation(Annotation(defn.TransientAnnot, cls.span))
    if !isEntityOrEvent(cls) then ci.derivedClassInfo(decls = ds).asInstanceOf[ClassInfo]
    else
      if cls.is(ModuleClass) then add("$info", Override, entityInfo.typeRef).addAnnotation(Annotation(defn.TransientAnnot, cls.span))
      else add("$info", Override | Method, ExprType((if isEvent(cls) then eventInfo else entityInfo).typeRef))
      // The value the property was created with, for code that must not see tweaks. LoomAnnotation connects it to the field.
      if !cls.is(Trait) then
        for s <- ci.decls.toList if isStoredNode(s) do add(s"${s.name}$$impl", Private | Method, ExprType(s.info.widenExpr.widen))
      if hasArgs(ci, cls) then
        add("argsHash", Override | Protected | Method, ExprType(defn.IntType))
        add("argsEquals", Override | Protected | Method, MethodType("arg$".toTermName :: Nil, entityCls.typeRef :: Nil, defn.BooleanType))
      val parents = if needsBase(ci, cls) then baseClass(cls).typeRef :: ci.declaredParents.tail else ci.declaredParents
      ci.derivedClassInfo(decls = ds, declaredParents = parents).asInstanceOf[ClassInfo]

  def transformTemplate(t: Template, cls: ClassSymbol)(using Context): Template =
    def companionInfo = if !isCompanion(cls) then Nil else
      val of = cls.companionClass.asClass
      ValDef(cls.info.decl("info".toTermName).symbol.asTerm, if NestedInfos.isNested(cls) then entityInfoRef(of) else newInfo(of, cls)).withSpan(t.span.focus) :: Nil
    if !isEntityOrEvent(cls) then cpy.Template(t)(body = infosFirst(t.body, companionInfo, cls))
    else
      checkTweakHandlers(cls)
      checkLinked(cls)
      val span = t.span.focus
      val self = This(cls)
      def member(n: String) = cls.info.decl(n.toTermName).symbol
      val infoDef = if cls.is(ModuleClass) then ValDef(member("$info").asTerm, if NestedInfos.isNested(cls) then entityInfoRef(cls) else newInfo(cls)).withSpan(span)
        else DefDef(member("$info").asTerm, entityInfoRef(cls)).withSpan(span)
      val storedNodes = if cls.is(Trait) then Nil else cls.info.decls.toList.filter(isStoredNode)
      val impls = storedNodes.map { s =>
        val impl = member(s"${s.name}$$impl").asTerm
        DefDef(impl, defaultValue(impl.info.widenExpr)).withSpan(span)
      }
      val as = if cls.is(ModuleClass) then Nil else args(cls.classInfo)
      val inner = NestedInfos.isNested(cls)
      val identity = if !hasArgs(cls.classInfo, cls) then Nil else
        def value(q: Tree, s: Symbol) = q.select(if isStoredNode(s) then member(s"${s.name}$$impl") else s)
        val helpers = ref(requiredModule("optimus.platform.PluginHelpers"))
        // outerEquals reads the field for the outer instance. dotc drops that field from a private class that never refers to it, so this does.
        val hash = as.foldLeft(if inner then This(cls.owner.enclosingClass.asClass).select(defn.Any_hashCode).appliedToNone else Literal(Constant(1)): Tree)((acc, s) =>
          applyOverloaded(helpers, "hashOf".toTermName, acc :: value(self, s) :: Nil, Nil, defn.IntType))
        val eq = DefDef(member("argsEquals").asTerm, { paramss =>
          val other = paramss.head.head
          other.select(defn.Any_isInstanceOf).appliedToType(if cls.typeParams.isEmpty then cls.typeRef else cls.typeRef.appliedTo(cls.typeParams.map(_ => TypeBounds.empty))).select(defn.Boolean_&&).appliedTo {
            val that = newSymbol(member("argsEquals"), "k$".toTermName, Synthetic, cls.appliedRef)
            Block(ValDef(that, other.select(defn.Any_asInstanceOf).appliedToType(cls.appliedRef)) :: Nil,
              ((if inner then helpers.select("outerEquals".toTermName).appliedTo(self, other) :: Nil else Nil) ++ as.map(s => value(self, s).equal(value(ref(that), s))))
                .reduceLeft((a, b) => a.select(defn.Boolean_&&).appliedTo(b)))
          }
        })
        DefDef(member("argsHash").asTerm, hash).withSpan(span) :: eq.withSpan(span) :: Nil
      val parents = if t.parents.head.tpe.classSymbol == defn.ObjectClass && !cls.is(Trait) then
        newDefault(baseClass(cls)).withSpan(t.parents.head.span) :: t.parents.tail else t.parents match
          // An event passes its valid time to the event it extends, whose parameter would otherwise get its default.
          case Apply(f, as) :: rest if isEvent(cls) && isEvent(f.symbol.owner) && !f.symbol.owner.is(Abstract) && as.nonEmpty =>
            Apply(f, as.init :+ self.select(member("validTime"))).withSpan(t.parents.head.span) :: rest
          case ps => ps
      if cls.is(ModuleClass) then cpy.Template(t)(parents = parents, body = infosFirst(t.body, companionInfo :+ infoDef, cls) ++ impls ++ identity)
      else cpy.Template(t)(parents = parents, body = t.body ++ impls ++ (infoDef :: identity))

  def isInfo(s: Symbol)(using Context) = s.exists && s.isTerm && !s.is(Method) && s.info.widen.derivesFrom(propertyInfo)

  /** The class that a property info describes. An entity object that is also a companion holds the infos of both. */
  private def described(info: Symbol, holder: ClassSymbol)(using Context): ClassSymbol =
    if isEntityObject(holder) && (!isCompanion(holder) || info.name.toString.endsWith("_info")) then holder else holder.companionClass.asClass

  /** A stored val that may have to be loaded is a node that no scenario affects. Its type isn't known when the info is created. */
  private def lazyVal(info: Tree, holder: ClassSymbol)(using Context): Tree =
    val cls = described(info.symbol, holder)
    if !cls.info.decl(info.symbol.name).alternatives.exists(d => isBlocking(d.symbol) && !d.symbol.hasAnnotation(nodeAnnot)) then info
    else new TreeMap {
      override def transform(t: Tree)(using Context) = t match
        case Apply(f, (n @ Literal(Constant(_: String))) :: (flags @ Literal(Constant(l: Long))) :: rest) if f.symbol.isConstructor =>
          cpy.Apply(t)(f, n :: Literal(Constant(l | probe.OptimusFlags.ScenarioIndependent)).withSpan(flags.span) :: rest)
        case _ => super.transform(t)
    }.transform(info)

  /** The rest of the body may call nodes of the entity, so the infos that the plugin added have to exist by then. */
  private def infosFirst(body: List[Tree], entityInfos: List[Tree], holder: ClassSymbol)(using Context): List[Tree] =
    val (infos, rest) = body.partition(d => isInfo(d.symbol) && !d.span.isSourceDerived)
    infos.map(lazyVal(_, holder)) ++ entityInfos ++ (if NestedInfos.isNested(holder) then Nil else links(holder)) ++ rest

  /** The entities of the current file that are inside a class, by the shared entity info that the plugin declared for each before typer. */
  private val nested = collection.mutable.LinkedHashMap[Symbol, ClassSymbol]()
  def findNested(tree: Tree)(using Context): Unit =
    nested.clear()
    tree.foreachSubTree {
      case t: TypeDef if t.isClassDef && isEntity(t.symbol) && NestedInfos.isNested(t.symbol) => nested(sharedInfo(t.symbol)) = t.symbol.asClass
      case _ =>
    }
  private def sharedInfo(cls: Symbol)(using Context): Symbol =
    NestedInfos.holder(cls).info.decl((NestedInfos.prefix(cls) + (if cls.is(ModuleClass) then "$info" else "info")).toTermName).symbol
  private def entityInfoRef(cls: Symbol)(using Context): Tree =
    if NestedInfos.isNested(cls) then ref(sharedInfo(cls)) else ref(cls.companionModule).select("info".toTermName)

  /** Creates the entity infos that are shared, after the property infos they list and in the order of inheritance. */
  def sharedInfos(t: Template, holder: ClassSymbol)(using Context): Template =
    val (infos, rest) = t.body.partition(d => nested.contains(d.symbol))
    if infos.isEmpty then t
    else
      val sorted = infos.sortBy(d => nested(d.symbol).baseClasses.size).flatMap { case d: ValDef =>
        val cls = nested(d.symbol)
        cpy.ValDef(d)(rhs = newInfo(cls, holder)) :: links(cls, holder) }
      val at = rest.lastIndexWhere(d => !d.span.isSourceDerived && (isInfo(d.symbol) || d.symbol.exists && (d.symbol.name.toString == "info" || d.symbol.name.toString == "$info"))) + 1
      cpy.Template(t)(body = rest.take(at) ++ sorted ++ rest.drop(at))

  /** The agent calls foo_:= with the value and the arguments of the node, and casts nothing. */
  private def checkTweakHandlers(cls: ClassSymbol)(using Context): Unit =
    def tweakable(c: Symbol, name: Name) = c.info.decl(name).alternatives.map(_.symbol).find(s => s.is(Method) && s.getAnnotation(nodeAnnot).exists(a =>
      a.arguments.exists { case NamedArg(n, Literal(Constant(true))) => n.toString == "tweak"; case Literal(Constant(true)) => true; case _ => false }))
    for h <- cls.info.decls.toList if h.is(Method) && h.name.toString.endsWith("_:=") do
      val name = h.name.toString.stripSuffix("_:=").toTermName
      tweakable(cls, name) match
        case None => if !(h.is(Override) && cls.baseClasses.exists(tweakable(_, name).isDefined)) then alarm(UNUSED_ALSO_SET(h.name, "no corresponding tweakable node"), h.srcPos)
        case Some(node) =>
          val expected = node.info.finalResultType.widenExpr :: node.info.stripPoly.paramInfoss.flatten
          val found = h.info.stripPoly.paramInfoss.flatten
          if !found.corresponds(expected)((f, e) => TypeErasure.erasure(f) =:= TypeErasure.erasure(e)) then
            alarm(WRONG_TWEAK_HANDLER_PARAM_TYPE(expected.map(_.show).mkString(", "), found.map(_.show).mkString(", ")), h.srcPos)
          if h.info.finalResultType.classSymbol != requiredClass("scala.collection.immutable.Seq") then
            alarm(WRONG_TWEAK_HANDLER_RETURN_TYPE(h.info.finalResultType.show), h.srcPos)

  /** @stored(childToParent = true) needs a set of stored entities. */
  private def checkLinked(cls: ClassSymbol)(using Context): Unit =
    if cls.companionModule.exists then for info <- cls.companionModule.moduleClass.info.decls.toList if info.isTerm && info.info.widenExpr.classSymbol.name.toString.startsWith("Child2Parent") do
      val s = cls.info.decl(info.name).symbol
      val tp = s.info.finalResultType.widenExpr.dealias
      val isSet = List("scala.collection.immutable.Set", "optimus.platform.CovariantSet").exists(n => { val c = getClassIfDefined(n); c.exists && tp.derivesFrom(c) })
      if !(isSet && tp.argInfos.headOption.exists { a => val c = a.hiBound.classSymbol; isEntity(c) && isStored(c) }) then
        alarm(CHILD_PARENT_MUST_BE_SET(), s.srcPos)

  /** The property info of a node, which is in the companion of its class, or beside the node in an entity object. */
  def infoOf(node: Symbol)(using Context): Option[Symbol] =
    val (holder, name) = if NestedInfos.isNested(node.owner) then (NestedInfos.holder(node.owner), NestedInfos.prefix(node.owner) + node.name + (if isEntityObject(node.owner) then "_info" else ""))
      else if isEntityObject(node.owner) then (node.owner, node.name.toString + "_info") else (node.owner.companionModule.moduleClass, node.name.toString)
    if !holder.exists then None else holder.info.decl(name.toTermName).alternatives.map(_.symbol).find(isInfo)
  private def infoRef(s: Symbol, from: ClassSymbol)(using Context) = if s.owner == from then This(from).select(s) else ref(s.owner.sourceModule).select(s)

  /** The nodes of an entity and its parents, without those that are overridden. */
  private def allNodes(cls: ClassSymbol)(using Context): List[Symbol] =
    cls.baseClasses.filter(isEntityOrEvent).foldLeft((List.empty[Symbol], Set.empty[Symbol])) { case ((found, overridden), c) =>
      val own = c.info.decls.toList.reverse.filter(s => (isDirect(s) || isPropertyVal(s)) && !overridden(s) && (c == cls || !s.is(Private)))
      (found ++ own, overridden ++ own.flatMap(_.allOverriddenSymbols))
    }._1

  def isPropertyVal(s: Symbol)(using Context) = s.isTerm && !s.isOneOf(Method | Lazy | Mutable) && !s.isAllOf(PrivateLocal) && !isInfo(s) && !isEntityObject(s.owner)

  /** info.matchOn = the infos of the nodes it overrides. Without this, a tweak of the property in the parent would miss the subclass. */
  private def links(holder: ClassSymbol)(using Context): List[Tree] = (if isEntityObject(holder) then links(holder, holder) else Nil) ++ (if isCompanion(holder) then links(holder.companionClass.asClass, holder) else Nil)
  private def links(cls: ClassSymbol, holder: ClassSymbol)(using Context): List[Tree] =
    def result(node: Symbol) = cls.thisType.memberInfo(node).finalResultType.widenExpr
    for
      node <- cls.info.decls.toList if isDirect(node)
      info <- infoOf(node).toList
      parents = for p <- node.allOverriddenSymbols.toList; i <- infoOf(p) if i.info.widen.classSymbol.fullName.toString.startsWith("optimus.graph.TwkPropertyInfo") && result(p) =:= result(node) yield i
      if parents.nonEmpty
    yield
      val f = infoRef(info, holder).select("matchOn_=".toTermName)
      f.appliedTo(list(parents.map(infoRef(_, holder)), f.tpe.widen.firstParamTypes.head.argInfos.head))

  private def list(ts: List[Tree], tp: Type)(using Context): Tree =
    ref(defn.ListModule).select(nme.apply).appliedToType(tp).appliedTo(SeqLiteral(ts, TypeTree(tp)).pipeRepeated(tp))
  private def newInfo(companion: ClassSymbol)(using Context): Tree = newInfo(if isEntityObject(companion) then companion else companion.companionClass.asClass, companion)
  private def newInfo(cls: ClassSymbol, companion: ClassSymbol)(using Context): Tree =
    val propType = propertyInfo.typeRef.appliedTo(TypeBounds.empty)
    val parents = cls.info.parents.map(_.classSymbol).filter(isEntityOrEvent)
    val common = clsOf(cls.typeRef) :: (if isEvent(cls) then Nil else Literal(Constant(isStored(cls))) :: Nil) ++ List(
      list(allNodes(cls).flatMap(infoOf).map(infoRef(_, companion)), propType),
      list(parents.map(p => entityInfoRef(p)), infoClass(cls).typeRef))
    if isEntityObject(cls) then New(moduleEntityInfo.typeRef, common)
    else New(infoClass(cls).typeRef, common ++ List(list(indexes(cls).map(infoRef(_, companion)), indexInfo.typeRef.appliedTo(TypeBounds.empty, TypeBounds.empty)), ref(defn.NoneModule)))

  /** The keys and indexes of an entity or event and its parents, from the companions of these. */
  private def indexes(cls: ClassSymbol)(using Context): List[Symbol] =
    def key(s: Symbol) = s.name.toString.stripSuffix("$keyInfo")
    cls.baseClasses.filter(isEntityOrEvent).map(_.companionModule).filter(_.exists)
      .flatMap(_.moduleClass.info.decls.toList.filter(s => s.isTerm && s.is(Lazy) && s.name.toString != "$keyInfo" && s.info.widen.derivesFrom(indexInfo)))
      .sortBy(key)

  /** new C(), where C may have other constructors as well. */
  private def newDefault(cls: ClassSymbol)(using Context): Tree =
    val ctor = cls.info.decl(nme.CONSTRUCTOR).alternatives.map(_.symbol).find(_.info.paramInfoss == List(Nil)).get
    New(cls.typeRef).select(ctor).appliedToNone

  extension (t: Tree) private def pipeRepeated(tp: Type)(using Context): Tree =
    Typed(t, TypeTree(defn.RepeatedParamType.appliedTo(tp)))

  /** The objects that only exist for typer to infer type arguments. */
  private def isTypes(s: Symbol)(using Context) =
    s.exists && s.is(ModuleClass) && (s.name.toString match { case "PropertyInfoTypes$" | "IndexPropertyInfoTypes$" => s.owner.fullName.toString == "optimus.graph"; case _ => false })

  def transformApply(tree: Apply, lift: Context ?=> (Tree, String) => Option[Tree])(using Context): Tree = tree.fun match
    case Apply(f @ TypeApply(of, tp :: Nil), info :: Nil) if isTypes(of.symbol.maybeOwner) => info.cast(tp.tpe).withSpan(tree.span)
    case TypeApply(f, _) if isTypes(f.symbol.maybeOwner) && f.symbol.name.toString == "of" => tree
    case TypeApply(f, _) if isTypes(f.symbol.maybeOwner) =>
      val name :: flags :: _ = tree.args: @unchecked
      val cls = tree.tpe.widen.classSymbol
      New(tree.tpe.widen, name :: flags :: cls.primaryConstructor.info.stripPoly.firstParamTypes.drop(2).map(_ => ref(defn.NilModule))).withSpan(tree.span)
    case _ => liftTweak(tree, lift)

  /** Whether x.foo := v is expected here, and whether v is then evaluated at once. By default it is; Tweaks.byName keeps v as code, to be
   *  evaluated where the tweak is used. */
  private case class TweakMode(expected: Boolean, byValue: Boolean, strict: Boolean)
  private val tweakMode = util.Property.Key[TweakMode]()
  def prepareApply(tree: Apply)(using Context): Context =
    val m = tree.fun.symbol
    if !m.exists || !m.is(Method) then ctx
    else
      val old = ctx.property(tweakMode).getOrElse(TweakMode(false, true, false))
      var mode = old
      if !tree.fun.isInstanceOf[Apply] && hasAnnot(m, "expectingTweaks") then mode = mode.copy(expected = true)
      if hasAnnot(m, "nodeLiftByValue") then mode = mode.copy(byValue = true, strict = true)
      else if hasAnnot(m, "nodeLiftByName") then mode = mode.copy(byValue = false, strict = true)
      if mode == old then ctx else ctx.fresh.setProperty(tweakMode, mode)

  /** What optimus_nodelift does for tweaks: the target of a tweak is the node x.foo$newNode(..) instead of its value,
   *  and x.foo := v passes v evaluated unless the tweak is by name. */
  private def liftTweak(tree: Apply, lift: Context ?=> (Tree, String) => Option[Tree])(using Context): Tree =
    val Apply(fun, args) = tree
    val m = fun.symbol
    if !m.exists || !m.is(Method) then tree
    else if hasAnnot(m, "nodeLift") || hasAnnot(m, "nodeLiftQueued") then
      // The method that replaces it takes all arguments in one list, so this waits for the last list.
      if tree.tpe.widen.isInstanceOf[MethodType] then tree
      else
        val (suffix, own, node) = if hasAnnot(m, "nodeLift") then ("$node", "$newNode", "optimus.graph.NodeKey") else ("$nodeQueued", "$queued", "optimus.graph.NodeFuture")
        val all = allArgs(tree)
        val target = m.owner.info.decl((m.name.toString + suffix).toTermName).alternatives.map(_.symbol)
          .find(_.info.stripPoly match { case mt: MethodType => mt.paramInfos.size == all.size && !mt.resType.isInstanceOf[MethodType]; case _ => false })
        target match
          case None => alarm(NODELIFT_NOMATCH(s"${m.owner.show}.${m.name}$suffix with ${all.size} parameters"), tree.srcPos); tree
          case Some(target) =>
            val lifted = all.zip(target.info.stripPoly.firstParamTypes).map((a, p) => if p.derivesFrom(requiredClass(node)) then lift(a, own) else Some(a))
            if lifted.contains(None) then { { val a = all(lifted.indexOf(None)); alarm(LIFT_NONTWEAK(a.show), a.srcPos) }; tree }
            else replaceMethod(methPart0(fun), target).appliedToArgs(lifted.flatten).withSpan(tree.span)
    else if hasAnnot(m, "tweakOperator") then
      val mode = ctx.property(tweakMode).getOrElse(TweakMode(false, true, false))
      val byName = m.info.stripPoly.firstParamTypes.headOption.exists(_.isInstanceOf[ExprType])
      if !mode.expected then alarm(USE_TWEAK_OPT_DIRECT(), tree.srcPos)
      if !mode.byValue then return tree
      if !byName then { if mode.strict then alarm(CANT_CONVERT_TO_BYVALUE(), tree.srcPos); return tree }
      val name = m.name.toString + "$withValue"
      val target = List(name, name.toTermName.encode.toString).map(n => m.owner.info.member(n.toTermName).symbol).find(_.exists)
      target match
        case Some(t) => cpy.Apply(tree)(replaceMethod(fun, t), args)
        case None => alarm(NODELIFT_NOMATCH(s"${m.owner.show}.$name"), tree.srcPos); tree
    else tree

  private def allArgs(t: Tree): List[Tree] = t match { case Apply(f, as) => allArgs(f) ++ as; case _ => Nil }
  /** The function without its arguments, but with its type arguments. */
  private def methPart0(t: Tree): Tree = t match { case Apply(f, _) => methPart0(f); case _ => t }
  private def hasAnnot(s: Symbol, n: String)(using Context) = s.annotations.exists(_.symbol.fullName.toString == s"optimus.platform.annotations.$n")
  private def replaceMethod(fun: Tree, to: Symbol)(using Context): Tree = fun match
    case TypeApply(f, targs) => cpy.TypeApply(fun)(replaceMethod(f, to), targs)
    case Select(q, _) => holder(q, to).select(to).withSpan(fun.span)
    case id: Ident => desugarIdent(id) match { case Select(q, _) => holder(q, to).select(to).withSpan(fun.span) }
  /** `import optimus.platform._` names the package, but the method is in its package object. */
  private def holder(q: Tree, member: Symbol)(using Context): Tree =
    if !q.symbol.is(Package) then q
    else q.tpe.decls.toList.find(s => s.isPackageObject && s.isTerm && s.moduleClass.derivesFrom(member.owner)).fold(q)(q.select(_))

/** The files in which the entity plugin lists the entities and embeddables of a module. Core uses them to find the subtypes of a type.
 *  An incremental compile keeps the entries of the classes that it does not compile and that still exist. */
class MetadataFiles(nodes: Nodes):
  import nodes.*
  private case class Entry(name: String, json: String)
  private val files = List("entity", "stored", "embeddable", "event").map(_ -> collection.mutable.Set[Entry]()).toMap
  private val compiled = collection.mutable.Set[String]()

  def add(cls: ClassSymbol)(using Context): Unit =
    compiled += binary(cls)
    val embeddable = isEmbeddable(cls)
    if isEntityOrEvent(cls) || embeddable then
      def entry(parents: List[Symbol]) =
        val flags = List("isTrait" -> cls.is(Trait), "isObject" -> cls.is(ModuleClass), "isAbstract" -> (!embeddable && cls.isOneOf(Trait | Abstract)), "isStorable" -> isStored(cls)).filter(_._2)
        def str(s: String) = "\"" + s + "\""
        Entry(binary(cls), (List("fullClassName" -> str(binary(cls)), "packageName" -> str(cls.enclosingPackageClass.fullName.toString))
          ++ flags.map((n, _) => n -> "true") ++ Option.when(parents.nonEmpty)("parentNames" -> parents.map(p => str(binary(p))).mkString("[", ", ", "]")))
          .map((k, v) => s"  ${str(k)}: $v").mkString("{\n", ",\n", "\n}"))
      // dotc adds a Mirror to the companions of case classes and to case objects.
      val parents = cls.info.parents.map(_.classSymbol).filter(!_.fullName.toString.startsWith("scala.deriving.Mirror"))
      def put(file: String, e: Entry) = files(file) += e
      put(if embeddable then "embeddable" else if isEvent(cls) then "event" else "entity", entry(if embeddable then parents.partition(_.name.toString != "Embeddable") match { case (a, b) => a ++ b } else parents))
      if isEntity(cls) && isStored(cls) then put("stored", entry(parents.filter(isStored)))

  def write()(using Context): Unit =
    val dir = ctx.settings.outputDir.value
    def exists(cls: String) =
      val path = cls.split('.')
      val pkg = path.init.foldLeft(dir)((d, n) => if d == null then null else d.lookupName(n, directory = true))
      pkg != null && pkg.lookupName(path.last + ".class", directory = false) != null
    for (file, entries) <- files do
      val old = dir.lookupName(file + ".json", directory = false)
      // The entries are those below: objects without nested braces.
      val previous = if old == null then Nil else "\\{[^{}]*\\}".r.findAllIn(String(old.toByteArray, "UTF-8")).toList.flatMap(e =>
        "\"fullClassName\": \"([^\"]*)\"".r.findFirstMatchIn(e).map(m => Entry(m.group(1), e)))
      val all = previous.filter(e => !compiled(e.name) && exists(e.name)) ++ entries
      if all.nonEmpty || previous.nonEmpty then
        val out = dir.fileNamed(file + ".json").output
        try out.write(all.sortBy(_.name).map(_.json).mkString("[", ", ", "]").getBytes("UTF-8")) finally out.close()
      entries.clear()
    compiled.clear()

  private def binary(s: Symbol)(using Context) =
    val pkg = s.enclosingPackageClass
    (if pkg.isEmptyPackage then "" else pkg.fullName.mangledString + ".") + s.asClass.flatName.mangledString
