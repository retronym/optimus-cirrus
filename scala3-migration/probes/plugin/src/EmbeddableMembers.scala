package probe

import dotty.tools.dotc.*
import ast.tpd
import core.*, Contexts.*, StdNames.*, Symbols.*, Types.*, Flags.*, Decorators.*, Constants.*, Annotations.*
import DenotTransformers.IdentityDenotTransformer
import plugins.PluginPhase

/** Equality of @embeddable and @stable case classes. Scala's own differs in two ways that matter where values are cache keys: a value that holds
 *  NaN isn't equal to itself, and fields marked @notPartOfIdentity count. The hash code is kept, as such values can be large.
 *  An @embeddable whose constructor is a @node also keeps one instance of each value. */
class EmbeddableMembers(nodes: Nodes) extends PluginPhase, IdentityDenotTransformer:
  self =>
  import tpd.*
  val phaseName = "optimus_embeddable"
  override val runsAfter = Set("postInlining")
  override val runsBefore = Set("firstTransform")
  override def changesMembers = true
  override def isEnabled(using Context) = nodes.optimus

  private def has(s: Symbol, name: String)(using Context) = s.annotations.exists(_.symbol.fullName.toString == "optimus.platform." + name)
  private def isStable(s: Symbol)(using Context) = has(s, "stable")
  private def isInterned(cls: Symbol)(using Context) = cls.primaryConstructor.exists && has(cls.primaryConstructor, "node")
  private def helper(n: String, args: List[Tree], tp: Type)(using Context) =
    applyOverloaded(ref(requiredModule("optimus.platform.PluginHelpers")), n.toTermName, args, Nil, tp)
  private def intern(cls: Symbol, v: Tree)(using Context) =
    val m = cls.companionModule.info.member("__intern".toTermName).suchThat(_.info.firstParamTypes.nonEmpty).symbol
    ref(cls.companionModule).select(m).appliedToType(v.tpe.widen).appliedTo(v)

  override def transformTypeDef(td: TypeDef)(using Context): Tree = td.rhs match
    case t: Template if td.symbol.is(Case) && !td.symbol.is(ModuleClass) && (nodes.isEmbeddable(td.symbol) || isStable(td.symbol)) =>
      cpy.TypeDef(td)(rhs = caseClass(td.symbol.asClass, t))
    case t: Template if td.symbol.is(ModuleClass) && nodes.isEmbeddable(td.symbol.linkedClass) && isInterned(td.symbol.linkedClass) =>
      val cls = td.symbol.linkedClass
      val register = td.symbol.info.member("__intern".toTermName).suchThat(_.info.firstParamTypes.isEmpty).symbol
      val body = t.body.map {
        case d: DefDef if d.symbol.name == nme.apply && d.symbol.is(Synthetic) => cpy.DefDef(d)(rhs = intern(cls, d.rhs))
        case s => s }
      cpy.TypeDef(td)(rhs = cpy.Template(t)(body = This(td.symbol.asClass).select(register).appliedToNone.withSpan(t.span.startPos) :: body))
    case _ => td

  private def caseClass(cls: ClassSymbol, t: Template)(using Context): Template =
    val fields = cls.caseAccessors.zip(cls.primaryConstructor.paramSymss.filter(_.forall(_.isTerm)).headOption.getOrElse(Nil)).collect { case (f, p) if !has(p, "notPartOfIdentity") && !has(f, "notPartOfIdentity") => f }
    def own(n: String) = t.body.collectFirst { case d: DefDef if d.symbol.name.toString == n && d.symbol.is(Synthetic) => d }
    // The others are errors, or have equality of their own.
    val rewritten = own("equals").isDefined && own("hashCode").isDefined && cls.isStatic && (cls.is(Final) || cls.is(Sealed) && cls.children.isEmpty)
    val hash = Option.when(rewritten && fields.nonEmpty) {
      val s = newSymbol(cls, "optimus$cachedHashcode".toTermName, Private | Mutable | Synthetic, defn.IntType, coord = cls.span.focus).enteredAfter(self)
      s.addAnnotation(Annotation(defn.TransientAnnot, cls.span.focus)); s }
    val interned = nodes.isEmbeddable(cls) && isInterned(cls)
    val body = t.body.map {
      case d: DefDef if rewritten && d.symbol.is(Synthetic) && d.symbol.name == nme.hashCode_ => cpy.DefDef(d)(rhs = hashCode(cls, d, fields, hash))
      case d: DefDef if d.symbol.name == nme.equals_ && d.symbol.allOverriddenSymbols.contains(defn.Any_equals) =>
        val that = ref(d.termParamss.head.head.symbol)
        cpy.DefDef(d)(rhs = if rewritten then equality(cls, d.symbol, that, fields, hash).withSpan(d.rhs.span) else
          // While values are interned only identical ones may match, whatever the class says.
          If(helper("strictEqualsIsActive", Nil, defn.BooleanType), helper("strictEquals", This(cls).asInstance(requiredClass("scala.Product").typeRef) :: that :: Nil, defn.BooleanType), d.rhs))
      case d: DefDef if interned && d.symbol.name == nme.copy && d.symbol.is(Synthetic) => cpy.DefDef(d)(rhs = intern(cls, d.rhs))
      case s => s }
    val readResolve = if !interned then Nil else
      val m = newSymbol(cls, "readResolve".toTermName, Method | Final | Synthetic, MethodType(Nil, defn.ObjectType), coord = cls.span.focus).enteredAfter(self)
      DefDef(m, intern(cls, This(cls)).asInstance(defn.ObjectType)) :: Nil
    cpy.Template(t)(body = hash.map(h => ValDef(h, Literal(Constant(0)))).toList ::: body ::: readResolve)

  /** PluginHelpers has no methods for Char. */
  private def operand(of: Tree, f: Symbol)(using Context): Tree =
    val v = of.select(f)
    if v.tpe.widen.classSymbol == defn.CharClass then v.select(defn.CharClass.requiredMethod(nme.toInt)) else v

  private def equality(cls: ClassSymbol, m: Symbol, other: Tree, fields: List[Symbol], hash: Option[TermSymbol])(using Context): Tree =
    val tp = cls.appliedRef
    def cost(f: Symbol) =
      val c = f.info.finalResultType.widenExpr.classSymbol
      if c.isPrimitiveValueClass then 0 else if c == defn.StringClass then 1 else if nodes.isEmbeddable(c) || isStable(c) then 2 else 3
    // The arguments of the type can't be tested.
    val erased = tp.widenDealias match { case AppliedType(c, as) => AppliedType(c, as.map(_ => TypeBounds.empty)); case t => t }
    val that = newSymbol(m, "that$".toTermName, Synthetic, tp)
    def sides(f: Symbol) = operand(This(cls), f) :: operand(ref(that), f) :: Nil
    val same = hash.map(h => helper("equalsAvoidingZero", sides(h), defn.BooleanType)).toList ++ fields.sortBy(cost).map(f => helper("equals", sides(f), defn.BooleanType))
    other.isInstance(erased).and(Block(ValDef(that, other.asInstance(tp)) :: Nil,
      if same.isEmpty then Literal(Constant(true)) else This(cls).select(defn.Object_eq).appliedTo(ref(that)).or(same.reduce(_.and(_)))))

  private def hashCode(cls: ClassSymbol, d: DefDef, fields: List[Symbol], hash: Option[TermSymbol])(using Context): Tree =
    // The hash code of a @stable class is the same in every process.
    val seed = Literal(Constant(d.symbol.fullName.toString.hashCode))
    val value = if !isStable(cls) then d.rhs
      else if fields.isEmpty then seed
      else helper("avoidZero", fields.foldLeft(seed: Tree)((h, f) => helper("hashOf", h :: This(cls).select(f) :: Nil, defn.IntType)) :: Nil, defn.IntType)
    hash.fold(value) { h =>
      def field = This(cls).select(h)
      Block(If(field.select(defn.Int_==).appliedTo(Literal(Constant(0))), Assign(field, value), unitLiteral) :: Nil, field) }
