package probe

import dotty.tools.dotc.*
import ast.tpd
import core.*, Contexts.*, Names.*, StdNames.*, Symbols.*, Types.*, Flags.*, Decorators.*, Constants.*
import Annotations.*, NameOps.*

/** The members that Optimus core expects of an entity and its companion, beyond the nodes themselves. They are added after
 *  pickling, as on 2.13. Covers top-level entity classes that are not @stored; anything else is reported as an error. */
class OptimusEntities(nodes: Nodes):
  import tpd.*, nodes.*

  private def entityImpl(using Context) = requiredClass("optimus.platform.storable.EntityImpl")
  private def entityCls(using Context) = requiredClass("optimus.platform.storable.Entity")
  private def entityInfo(using Context) = requiredClass("optimus.entity.EntityInfo")
  private def classEntityInfo(using Context) = requiredClass("optimus.entity.ClassEntityInfo")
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
      add("$info", Override | Method, ExprType(entityInfo.typeRef))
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
      cpy.Template(t)(body = t.body :+ ValDef(sym, newInfo(cls)).withSpan(t.span.focus))
    else
      if !cls.isStatic || cls.is(ModuleClass) then report.error("entityprobe supports only top-level entity classes", t.srcPos)
      if cls.annotations.exists(_.symbol.fullName.toString == "optimus.platform.stored") then report.error("entityprobe does not support @stored", t.srcPos)
      val span = t.span.focus
      val self = This(cls)
      def member(n: String) = cls.info.decl(n.toTermName).symbol
      val infoDef = DefDef(member("$info").asTerm, ref(cls.companionModule).select("info".toTermName)).withSpan(span)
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
          other.select(defn.Any_isInstanceOf).appliedToType(cls.typeRef).select(defn.Boolean_&&).appliedTo {
            val that = newSymbol(member("argsEquals"), "k$".toTermName, Synthetic, cls.typeRef)
            Block(ValDef(that, other.select(defn.Any_asInstanceOf).appliedToType(cls.typeRef)) :: Nil,
              as.map(s => value(self, s).equal(value(ref(that), s))).reduceLeft((a, b) => a.select(defn.Boolean_&&).appliedTo(b)))
          }
        })
        DefDef(member("argsHash").asTerm, hash).withSpan(span) :: eq.withSpan(span) :: Nil
      val parents = if t.parents.head.tpe.classSymbol == defn.ObjectClass && !cls.is(Trait) then
        New(entityImpl.typeRef, Nil).withSpan(t.parents.head.span) :: t.parents.tail else t.parents
      cpy.Template(t)(parents = parents, body = t.body ++ impls ++ (infoDef :: identity))

  private def newInfo(companion: ClassSymbol)(using Context): Tree =
    val cls = companion.companionClass.asClass
    // On 2.13 the plugin lists them last to first.
    val props = companion.info.decls.toList.filter(s => s.isTerm && !s.is(Method) && s.info.widen.derivesFrom(propertyInfo)).reverse
    val propType = propertyInfo.typeRef.appliedTo(TypeBounds.empty)
    val parents = cls.info.parents.map(_.classSymbol).filter(isEntity)
    def list(ts: List[Tree], tp: Type) =
      ref(defn.ListModule).select(nme.apply).appliedToType(tp).appliedTo(SeqLiteral(ts, TypeTree(tp)).pipeRepeated(tp))
    New(classEntityInfo.typeRef, List(
      clsOf(cls.typeRef), Literal(Constant(false)),
      list(props.map(p => This(companion).select(p)), propType),
      list(parents.map(p => ref(p.companionModule).select("info".toTermName)), classEntityInfo.typeRef),
      ref(defn.NilModule), ref(defn.NoneModule)))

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
    case Select(q, _) => q.select(to).withSpan(fun.span)
    case id: Ident => desugarIdent(id) match { case Select(q, _) => q.select(to).withSpan(fun.span) }
