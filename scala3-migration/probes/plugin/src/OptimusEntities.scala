package probe

import dotty.tools.dotc.*
import ast.tpd
import core.*, Contexts.*, Names.*, StdNames.*, Symbols.*, Types.*, Flags.*, Decorators.*, Constants.*
import Annotations.*, NameOps.*

/** The members that Optimus core expects of an entity and its companion, beyond the nodes themselves. They are added after
 *  pickling, as on 2.13. Covers entity classes that are top-level or in an object, and entity objects. The vals of a @stored entity are
 *  described, but keys and indexes are not covered. */
class OptimusEntities(nodes: Nodes):
  import tpd.*, nodes.*

  private def entityImpl(using Context) = requiredClass("optimus.platform.storable.EntityImpl")
  private def entityCls(using Context) = requiredClass("optimus.platform.storable.Entity")
  private def entityInfo(using Context) = requiredClass("optimus.entity.EntityInfo")
  private def classEntityInfo(using Context) = requiredClass("optimus.entity.ClassEntityInfo")
  private def moduleEntityInfo(using Context) = requiredClass("optimus.entity.ModuleEntityInfo")
  private def isEntityObject(s: Symbol)(using Context) = s.is(ModuleClass) && isEntity(s)
  private def propertyInfo(using Context) = requiredClass("optimus.graph.PropertyInfo")

  private def isCompanion(s: Symbol)(using Context) = s.is(ModuleClass) && isEntity(s.companionClass)
  def applies(s: Symbol)(using Context): Boolean = isEntity(s) || isCompanion(s)

  private def args(ci: ClassInfo)(using Context) = ci.decls.toList.filter(s => s.isTerm && s.is(ParamAccessor) && !s.is(Method))
  private def hasArgs(ci: ClassInfo, cls: Symbol)(using Context) = !cls.isOneOf(Trait | Abstract) && args(ci).nonEmpty
  private def needsBase(ci: ClassInfo, cls: Symbol)(using Context) =
    isEntity(cls) && !cls.is(Trait) && ci.declaredParents.head.classSymbol == defn.ObjectClass

  def transformInfo(ci: ClassInfo, cls: Symbol)(using Context): ClassInfo =
    val ds = ci.decls.cloneScope
    def add(name: String, flags: FlagSet, tp: Type) =
      val s = newSymbol(cls, name.toTermName, flags | Synthetic, tp)
      ds.enter(s)
      s
    if isCompanion(cls) then
      add("info", Override, classEntityInfo.typeRef).addAnnotation(Annotation(defn.TransientAnnot, cls.span))
      ci.derivedClassInfo(decls = ds).asInstanceOf[ClassInfo]
    else
      if cls.is(ModuleClass) then add("$info", Override, entityInfo.typeRef).addAnnotation(Annotation(defn.TransientAnnot, cls.span))
      else add("$info", Override | Method, ExprType(entityInfo.typeRef))
      // The value the property was created with, for code that must not see tweaks. LoomAnnotation connects it to the field.
      if !cls.is(Trait) then
        for s <- ci.decls.toList if isStoredNode(s) do add(s"${s.name}$$impl", Private | Method, ExprType(s.info.widenExpr.widen))
      if hasArgs(ci, cls) then
        add("argsHash", Override | Protected | Method, ExprType(defn.IntType))
        add("argsEquals", Override | Protected | Method, MethodType("arg$".toTermName :: Nil, entityCls.typeRef :: Nil, defn.BooleanType))
      val parents = if needsBase(ci, cls) then entityImpl.typeRef :: ci.declaredParents.tail else ci.declaredParents
      ci.derivedClassInfo(decls = ds, declaredParents = parents).asInstanceOf[ClassInfo]

  def transformTemplate(t: Template, cls: ClassSymbol)(using Context): Template =
    if isCompanion(cls) then
      val sym = cls.info.decl("info".toTermName).symbol.asTerm
      cpy.Template(t)(body = infosFirst(t.body, ValDef(sym, newInfo(cls)).withSpan(t.span.focus), cls))
    else
      if !cls.isStatic then report.error("entityprobe supports only entities that are top-level or in an object", t.srcPos)
      if cls.is(ModuleClass) && isEntity(cls.companionClass) then report.error("entityprobe does not support an entity object with an entity class of the same name", t.srcPos)
      if cls.is(ModuleClass) && cls.info.decls.exists(isStoredNode) then report.error("entityprobe does not support node vals in entity objects", t.srcPos)
      for d <- cls.info.decls.toList if List("key", "indexed").exists(n => d.annotations.exists(_.symbol.fullName.toString == s"optimus.platform.$n")) do
        report.error("entityprobe does not support keys and indexes", d.srcPos)
      val span = t.span.focus
      val self = This(cls)
      def member(n: String) = cls.info.decl(n.toTermName).symbol
      val infoDef = if cls.is(ModuleClass) then ValDef(member("$info").asTerm, newInfo(cls)).withSpan(span)
        else DefDef(member("$info").asTerm, ref(cls.companionModule).select("info".toTermName)).withSpan(span)
      val storedNodes = cls.info.decls.toList.filter(isStoredNode).filterNot(_ => cls.is(Trait))
      val impls = storedNodes.map { s =>
        val impl = member(s"${s.name}$$impl").asTerm
        DefDef(impl, defaultValue(impl.info.widenExpr)).withSpan(span)
      }
      val as = args(cls.classInfo)
      val identity = if !hasArgs(cls.classInfo, cls) then Nil else
        def value(q: Tree, s: Symbol) = q.select(if isStoredNode(s) then member(s"${s.name}$$impl") else s)
        val helpers = ref(requiredModule("optimus.platform.PluginHelpers"))
        val hash = as.foldLeft(Literal(Constant(1)): Tree)((acc, s) =>
          applyOverloaded(helpers, "hashOf".toTermName, acc :: value(self, s) :: Nil, Nil, defn.IntType))
        val eq = DefDef(member("argsEquals").asTerm, { paramss =>
          val other = paramss.head.head
          other.select(defn.Any_isInstanceOf).appliedToType(if cls.typeParams.isEmpty then cls.typeRef else cls.typeRef.appliedTo(cls.typeParams.map(_ => TypeBounds.empty))).select(defn.Boolean_&&).appliedTo {
            val that = newSymbol(member("argsEquals"), "k$".toTermName, Synthetic, cls.appliedRef)
            Block(ValDef(that, other.select(defn.Any_asInstanceOf).appliedToType(cls.appliedRef)) :: Nil,
              as.map(s => value(self, s).equal(value(ref(that), s))).reduceLeft((a, b) => a.select(defn.Boolean_&&).appliedTo(b)))
          }
        })
        DefDef(member("argsHash").asTerm, hash).withSpan(span) :: eq.withSpan(span) :: Nil
      val parents = if t.parents.head.tpe.classSymbol == defn.ObjectClass && !cls.is(Trait) then
        New(entityImpl.typeRef, Nil).withSpan(t.parents.head.span) :: t.parents.tail else t.parents
      if cls.is(ModuleClass) then cpy.Template(t)(parents = parents, body = infosFirst(t.body, infoDef, cls))
      else cpy.Template(t)(parents = parents, body = t.body ++ impls ++ (infoDef :: identity))

  def isInfo(s: Symbol)(using Context) = s.exists && s.isTerm && !s.is(Method) && s.info.widen.derivesFrom(propertyInfo)

  /** The rest of the body may call nodes of the entity, so the infos that the plugin added have to exist by then. */
  private def infosFirst(body: List[Tree], entityInfo: Tree, holder: ClassSymbol)(using Context): List[Tree] =
    val (infos, rest) = body.partition(d => isInfo(d.symbol) && !d.span.isSourceDerived)
    infos ++ (entityInfo :: links(holder)) ++ rest

  /** The property info of a node, which is in the companion of its class, or beside the node in an entity object. */
  private def infoOf(node: Symbol)(using Context): Option[Symbol] =
    val (holder, name) = if isEntityObject(node.owner) then (node.owner, node.name.toString + "_info") else (node.owner.companionModule.moduleClass, node.name.toString)
    if !holder.exists then None else holder.info.decl(name.toTermName).alternatives.map(_.symbol).find(isInfo)
  private def infoRef(s: Symbol, from: ClassSymbol)(using Context) = if s.owner == from then This(from).select(s) else ref(s.owner.sourceModule).select(s)

  /** The nodes of an entity and its parents, without those that are overridden. */
  private def allNodes(cls: ClassSymbol)(using Context): List[Symbol] =
    cls.baseClasses.filter(isEntity).foldLeft((List.empty[Symbol], Set.empty[Symbol])) { case ((found, overridden), c) =>
      val own = c.info.decls.toList.reverse.filter(s => (isDirect(s) || isPropertyVal(s)) && !overridden(s) && (c == cls || !s.is(Private)))
      (found ++ own, overridden ++ own.flatMap(_.allOverriddenSymbols))
    }._1

  private def isPropertyVal(s: Symbol)(using Context) = s.isTerm && !s.isOneOf(Method | Lazy | Mutable) && !s.isAllOf(PrivateLocal) && !isInfo(s) && !isEntityObject(s.owner)

  /** info.matchOn = the infos of the nodes it overrides. Without this, a tweak of the property in the parent would miss the subclass. */
  private def links(holder: ClassSymbol)(using Context): List[Tree] =
    def result(s: Symbol) = s.info.widen.argInfos.lastOption
    val cls = if isEntityObject(holder) then holder else holder.companionClass.asClass
    for
      node <- cls.info.decls.toList if isDirect(node)
      info <- infoOf(node).toList
      parents = node.allOverriddenSymbols.toList.flatMap(infoOf).filter(p =>
        p.info.widen.classSymbol.fullName.toString.startsWith("optimus.graph.TwkPropertyInfo") && result(p).exists(r => result(info).exists(_ =:= r)))
      if parents.nonEmpty
    yield
      val f = infoRef(info, holder).select("matchOn_=".toTermName)
      f.appliedTo(list(parents.map(infoRef(_, holder)), f.tpe.widen.firstParamTypes.head.argInfos.head))

  private def list(ts: List[Tree], tp: Type)(using Context): Tree =
    ref(defn.ListModule).select(nme.apply).appliedToType(tp).appliedTo(SeqLiteral(ts, TypeTree(tp)).pipeRepeated(tp))
  private def newInfo(companion: ClassSymbol)(using Context): Tree =
    val cls = if isEntityObject(companion) then companion else companion.companionClass.asClass
    val propType = propertyInfo.typeRef.appliedTo(TypeBounds.empty)
    val parents = cls.info.parents.map(_.classSymbol).filter(isEntity)
    val common = List(
      clsOf(cls.typeRef), Literal(Constant(isStored(cls))),
      list(allNodes(cls).flatMap(infoOf).map(infoRef(_, companion)), propType),
      list(parents.map(p => ref(p.companionModule).select("info".toTermName)), classEntityInfo.typeRef))
    if isEntityObject(companion) then New(moduleEntityInfo.typeRef, common)
    else New(classEntityInfo.typeRef, common ++ List(ref(defn.NilModule), ref(defn.NoneModule)))

  extension (t: Tree) private def pipeRepeated(tp: Type)(using Context): Tree =
    Typed(t, TypeTree(defn.RepeatedParamType.appliedTo(tp)))

  private def types(using Context) = getClassIfDefined("optimus.graph.PropertyInfoTypes$")

  def transformApply(tree: Apply, lift: Context ?=> Tree => Option[Tree])(using Context): Tree = tree.fun match
    // PropertyInfoTypes only exists for typer to infer the type arguments.
    case TypeApply(f, _) if types.exists && f.symbol.maybeOwner == types =>
      val name :: flags :: _ = tree.args: @unchecked
      val cls = tree.tpe.widen.classSymbol
      New(tree.tpe.widen, name :: flags :: cls.primaryConstructor.info.stripPoly.firstParamTypes.drop(2).map(_ => ref(defn.NilModule))).withSpan(tree.span)
    case _ => liftTweak(tree, lift)

  /** What optimus_nodelift does for tweaks: the target of a tweak is the node x.foo$newNode(..) instead of its value,
   *  and x.foo := v passes v evaluated. */
  private def liftTweak(tree: Apply, lift: Context ?=> Tree => Option[Tree])(using Context): Tree =
    val Apply(fun, args) = tree
    val m = fun.symbol
    if !m.exists || !m.is(Method) then tree
    else if hasAnnot(m, "nodeLift") then
      val target = m.owner.info.member((m.name.toString + "$node").toTermName).symbol
      lift(args.head) match
        case Some(node) if target.exists => replaceMethod(fun, target).appliedTo(node).withSpan(tree.span)
        case _ => report.error("only a node can be tweaked", args.head.srcPos); tree
    else if hasAnnot(m, "tweakOperator") && m.info.stripPoly.firstParamTypes.headOption.exists(_.isInstanceOf[ExprType]) then
      val name = m.name.toString + "$withValue"
      val target = List(name, name.toTermName.encode.toString).map(n => m.owner.info.member(n.toTermName).symbol).find(_.exists)
      target match
        case Some(t) => cpy.Apply(tree)(replaceMethod(fun, t), args)
        case None => report.error(s"no $name in ${m.owner.show}", tree.srcPos); tree
    else tree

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
 *  This overwrites them, so it is only right for a full compile. */
class MetadataFiles(nodes: Nodes):
  import nodes.*
  private case class Entry(name: String, json: String)
  private val files = collection.mutable.Map[String, collection.mutable.Set[Entry]]()

  def add(cls: ClassSymbol)(using Context): Unit =
    val embeddable = isEmbeddable(cls)
    if isEntity(cls) || embeddable then
      def entry(parents: List[Symbol]) =
        val flags = List("isTrait" -> cls.is(Trait), "isObject" -> cls.is(ModuleClass), "isAbstract" -> cls.isOneOf(Trait | Abstract), "isStorable" -> isStored(cls)).filter(_._2)
        def str(s: String) = "\"" + s + "\""
        Entry(binary(cls), (List("fullClassName" -> str(binary(cls)), "packageName" -> str(cls.enclosingPackageClass.fullName.toString))
          ++ flags.map((n, _) => n -> "true") ++ Option.when(parents.nonEmpty)("parentNames" -> parents.map(p => str(binary(p))).mkString("[", ", ", "]")))
          .map((k, v) => s"  ${str(k)}: $v").mkString("{\n", ",\n", "\n}"))
      val parents = cls.info.parents.map(_.classSymbol)
      def put(file: String, e: Entry) = files.getOrElseUpdate(file, collection.mutable.Set()) += e
      put(if embeddable then "embeddable" else "entity", entry(parents))
      if isEntity(cls) && isStored(cls) then put("stored", entry(parents.filter(isStored)))

  def write()(using Context): Unit =
    for (file, entries) <- files do
      val out = ctx.settings.outputDir.value.fileNamed(file + ".json").output
      try out.write(entries.toList.sortBy(_.name).map(_.json).mkString("[", ", ", "]").getBytes("UTF-8")) finally out.close()

  private def binary(s: Symbol)(using Context) =
    val pkg = s.enclosingPackageClass
    (if pkg.isEmptyPackage then "" else pkg.fullName.mangledString + ".") + s.asClass.flatName.mangledString
