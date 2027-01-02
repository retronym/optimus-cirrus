package probe

import dotty.tools.dotc.*
import ast.tpd
import core.*, Contexts.*, Names.*, StdNames.*, Symbols.*, Types.*, Flags.*, Decorators.*
import plugins.PluginPhase
import util.Property

/** The part of optimus_autoasync that changes results or concurrency when nodes run in loom mode:
 *  - a collection method whose closure calls nodes runs these at the same time, or in order if the closure may have side effects
 *  - a method that takes closures or by-name arguments is replaced by its variant that takes node functions, if these call nodes
 *
 *  2.13 also inlines the methods of Option and Either, foreach, and Map.getOrElse, so that no closure is left to block a thread.
 *  In loom mode nothing blocks, so that isn't needed. Its warnings are left to the 2.13 build, which compiles the same sources.
 *  This comes after inlining, as the calls may be in the expansion of a macro. */
class AutoAsync(nodes: Nodes) extends PluginPhase:
  import tpd.*, nodes.*
  val phaseName = "optimus_autoasync"
  override val runsAfter = Set("postInlining")
  override val runsBefore = Set("optimus_generatenodemethods")
  override def isEnabled(using Context) = nodes.optimus && getClassIfDefined("optimus.platform.AsyncBase").exists

  /** Set in the arguments of a method that promises that the closures in them can run in any order. */
  private object Parallelizable extends Property.Key[Unit]

  private def has(s: Symbol, annot: String)(using Context): Boolean =
    s.exists && { val c = getClassIfDefined(s"optimus.platform.$annot"); c.exists && s.hasAnnotation(c) }
  private def isAsyncCall(s: Symbol)(using Context): Boolean =
    s.exists && s.isTerm && (has(s, "annotations.nodeSync") || isDirect(s) || has(s, "async"))
  private def params(f: Tree)(using Context): List[Symbol] = f.symbol.paramSymss.filterNot(_.exists(_.isType)).lift(termClauses(f)).getOrElse(Nil)
  /** How many argument lists come before the one that f is applied to. */
  private def termClauses(f: Tree)(using Context): Int = f match
    case Apply(g, _) => termClauses(g) + 1
    case TypeApply(g, _) => termClauses(g)
    case _ => 0

  private def strip(t: Tree): Tree = t match
    case Inlined(_, Nil, e) => strip(e)
    case Typed(e, _) => strip(e)
    case Block(Nil, e) => strip(e)
    case _ => t
  private def closure(t: Tree)(using Context): Option[DefDef] = strip(t) match { case closureDef(d) => Some(d); case _ => None }

  /** These run their closures at once, so a call with an async closure is async itself. */
  private val immediate = Set("map", "flatMap", "foreach", "filter", "filterNot", "withFilter", "exists", "forall", "fold", "getOrElse", "orElse")
  private def runsClosures(s: Symbol)(using Context): Boolean =
    s.exists && s.maybeOwner.isClass && immediate(s.name.toString) && {
      val o = s.owner.fullName.toString
      o.startsWith("scala.Option") || o.startsWith("scala.util.Either") || s.name.toString == "foreach" && o.startsWith("scala.collection.") || s.name.toString == "getOrElse" && o.startsWith("scala.collection.") }

  /** Whether evaluating t calls a node. Closures and by-name arguments run later. */
  private def callsNode(t: Tree)(using Context): Boolean = new TreeAccumulator[Boolean] {
    def apply(b: Boolean, t: Tree)(using Context) = b || (t match
      case closureDef(_) => false
      // Creating the object of an anonymous class runs its initializers.
      case TypeDef(_, body: Template) => t.symbol.isAnonymousClass && body.body.exists { case _: DefDef | _: TypeDef => false; case s => apply(false, s) }
      case _: DefDef | _: TypeDef => false
      case t: RefTree if isAsyncCall(t.symbol) => true
      case Apply(f, args) => f.tpe.widen match
        case mt: MethodType =>
          val now = runsClosures(f.symbol)
          args.zip(mt.paramInfos).foldLeft(apply(b, f)) { case (b, (a, p)) =>
            if now && isAsyncArg(a, p) then true
            else if has(f.symbol, "annotations.nodeLift") || has(f.symbol, "annotations.nodeLiftQueued") then target(b, a)
            else if p.isInstanceOf[ExprType] then b else apply(b, a) }
        case _ => foldOver(b, t)
      case _ => foldOver(b, t))
    /** The argument only names a node, as in a tweak, but the entity and the arguments of the node are evaluated. */
    private def target(b: Boolean, t: Tree)(using Context): Boolean = strip(t) match
      case Apply(f, args) => args.foldLeft(target(b, f))(apply)
      case TypeApply(f, _) => target(b, f)
      case Select(q, _) => apply(b, q)
      case _: Ident => b
      case t => apply(b, t)
  }.apply(false, t)

  /** Whether an argument for a parameter of type p is code that runs later and calls a node. */
  private def isAsyncArg(a: Tree, p: Type)(using Context): Boolean =
    if p.isInstanceOf[ExprType] then callsNode(a) else closure(a).exists(d => callsNode(d.rhs))

  /** 2.13 leaves closures with try alone. */
  private def hasTry(t: Tree)(using Context): Boolean = new TreeAccumulator[Boolean] {
    def apply(b: Boolean, t: Tree)(using Context) = b || (t match
      case _: Try => true
      case closureDef(_) => false
      case _ => foldOver(b, t))
  }.apply(false, closure(t).fold(t)(_.rhs))

  // Referential transparency

  private def nameOf(tp: Type)(using Context): String =
    val s = tp.widen.dealias.classSymbol
    if !s.exists then tp.show else s.fullName.toString.split('.').map(_.stripSuffix("$")).mkString(".")

  private def isSafe(f: Tree, obj: Tree, meth: String)(using Context): Boolean =
    val s = f.symbol; val on = nameOf(obj.tpe); val objSym = obj.symbol
    def isCase(c: Symbol) = c.exists && c.is(Case)
    def caseMethod = isCase(s) || s.is(CaseAccessor) || isCase(s.maybeOwner.companionClass) && Set("apply", "unapply")(meth) && s.is(Synthetic) ||
      isCase(obj.tpe.widen.classSymbol) && meth == "copy"
    def generated = isAsyncCall(s) || has(s, "annotations.nodeSyncLift") || has(s, "annotations.autoGenCreation")
      || meth == "apply" && obj.tpe.widen.classSymbol.is(ModuleClass) && isEntity(obj.tpe.widen.classSymbol.companionClass) && obj.tpe.widen.classSymbol.info.decl(nme.apply).alternatives.sizeIs == 1
    def implicits = s.isOneOf(GivenOrImplicit) || objSym.exists && objSym.isOneOf(GivenOrImplicit)
    caseMethod || implicits || generated || SafeApis.methods(meth) || SafeApis.isSafeClass(on) || SafeApis.methodsOf.get(on).exists(_(meth)) ||
      SafeApis.Immutable.matches(on) || on.startsWith("optimus.platform.relational.tree") ||
      on == "scala.xml.NodeBuffer" && (objSym.name.toString == "$buf" || meth == "<init>") || meth == "synchronized" || on.startsWith("java.time") && meth != "now"

  /** Whether calls of the closure can run at the same time. */
  private def isTransparent(body: Tree)(using Context): Boolean = ctx.property(Parallelizable).isDefined || new TreeAccumulator[Boolean] {
    def apply(ok: Boolean, t: Tree)(using Context) = ok && (t match
      case a @ Apply(f, _) if f.symbol.exists && !(f.tpe.widen match { case mt: MethodType => mt.isImplicitMethod; case _ => false }) =>
        val sel = f match { case TypeApply(s, _) => select(s); case s => select(s) }
        sel match
          case Some(Select(obj, _)) =>
            val s = f.symbol; val cls = obj.tpe.widen.classSymbol
            val rt = has(s, "annotations.parallelizable"); val rs = has(s, "annotations.sequential")
            if rs || (has(s, "async") || has(cls, "annotations.sequential")) && !rt then false
            else if rt || has(cls, "annotations.parallelizable") then obj.symbol.name.toString == "inlineRT" || foldOver(true, t)
            else isSafe(f, obj, s.name.toString) && foldOver(true, t)
          case None => foldOver(true, t)
      // A var of a trait that is a tweakable val doesn't change either.
      case r: RefTree if r.symbol.is(Mutable) => false
      case _ => foldOver(ok, t))
  }.apply(true, body)

  /** A method that is called by its name alone may still be a member of something. */
  private def select(t: Tree)(using Context): Option[Select] = t match
    case s: Select => Some(s)
    case i: Ident => desugarIdent(i) match { case s: Select => Some(s); case _ => None }
    case _ => None

  // Collections

  private val iterations = Set("find", "map", "flatMap", "filter", "filterNot", "groupBy", "forall", "exists", "minBy", "maxBy", "count")
  private def internals(using Context) = requiredModule("optimus.platform.AsyncInternals")
  private def isStrictIterable(tp: Type)(using Context): Boolean =
    val w = tp.widen
    w.derivesFrom(requiredClass("scala.collection.Iterable")) && !w.derivesFrom(requiredClass("scala.collection.View"))
  private def isAsyncOff(t: Tree)(using Context) = t match
    case Apply(f, _) => f.symbol.name.toString == "asyncOff" || f.symbol.maybeOwner.name.toString == "asyncOff$"
    case _ => t.symbol.exists && t.symbol.name.toString == "asyncOff"

  /** AsyncInternals.par(coll), or seq(coll), and the type of the collection. */
  private def wrap(coll: Tree, how: String)(using Context): (Tree, Type) =
    val iterable = requiredClass("scala.collection.Iterable")
    val cc = coll.tpe.widen
    val elem = cc.baseType(iterable).argInfos.head.hiBound
    val m = internals.info.member(how.toTermName).alternatives.map(_.symbol).find(s => s.info.paramInfoss.flatten.sizeIs == (if how == "par" then 1 else 2)).get
    val f = ref(internals).select(m).appliedToTypes(elem :: cc :: Nil)
    val args = f.tpe.widen.firstParamTypes match { case c :: rest => coll.cast(c) :: rest.map(_ => Literal(Constants.Constant(null))) }
    (f.appliedToArgs(args), cc)

  /** The BuildFrom that the collection method would have found for its result, where `ord` is the ordering that it got. */
  private def buildFrom(meth: Symbol, tp: Type, ord: List[Tree])(using Context): Tree =
    val module = requiredModule("scala.collection.BuildFrom")
    def cls(n: String) = requiredClass(s"scala.collection.$n")
    def any(n: Int) = List.fill(n)(defn.AnyType)
    val owners = meth :: meth.allOverriddenSymbols.toList
    def from(n: String) = owners.exists(_.owner == cls(n))
    val map = Set("map", "flatMap")
    val (name, targs) =
      if ord.nonEmpty && from("SortedMapOps") then "buildFromSortedMapOps" -> (cls("SortedMap").typeRef :: any(4))
      else if ord.nonEmpty && from("SortedSetOps") then "buildFromSortedSetOps" -> (cls("SortedSet").typeRef :: any(2))
      else if from("MapOps") && !from("IterableOps") then "buildFromMapOps" -> (cls("Map").typeRef :: any(4))
      else if from("BitSetOps") then "buildFromBitSet" -> (cls("BitSet").typeRef :: Nil)
      else "buildFromIterableOps" -> (cls("Iterable").typeRef :: any(2))
    val f = ref(module).select(name.toTermName).appliedToTypes(targs)
    (if ord.isEmpty then f else f.appliedToArgs(ord.map(_.cast(f.tpe.widen.firstParamTypes.head)))).cast(tp)

  /** coll.op[targs](f)(ordering), where f calls nodes. */
  private def collectionCall(tree: Apply)(using Context): Option[Tree] =
    val (inner, ord) = tree match { case Apply(a: Apply, os) => (a, os); case _ => (tree, Nil) }
    val (sel, targs) = inner.fun match { case TypeApply(s, ts) => (s, ts); case s => (s, Nil) }
    (sel, inner.args) match
      case (Select(coll, n), f :: Nil) if iterations(n.toString) && isStrictIterable(coll.tpe) && !isAsyncOff(coll) && isAsyncArg(f, NoType)
          && sel.symbol.owner.fullName.toString.startsWith("scala.") && !List(coll, f).exists(hasTry) =>
        val how = if n.toString != "find" && isTransparent(closure(f).get.rhs) then "par" else "seq"
        val (async, cc) = wrap(coll, how)
        val res = if n.toString == "map" || n.toString == "flatMap" then
          val elem = targs.map(_.tpe) match { case t :: Nil => t; case Nil => closure(f).get.tpt.tpe; case ts => defn.tupleType(ts) }
          val auto = async.select("auto".toTermName).appliedToTypes(elem :: tree.tpe.widen :: Nil)
          val call = auto.appliedTo(buildFrom(sel.symbol, auto.tpe.widen.firstParamTypes.head, ord)).select(n.toTermName)
          call.appliedTo(f)
        else
          val op = async.select(async.tpe.widen.member(n).alternatives.map(_.symbol).find(has(_, "annotations.nodeSync")).get)
          val f1 = op.appliedToTypes(targs.map(_.tpe)).appliedTo(f)
          if ord.isEmpty then f1 else f1.appliedToArgs(ord)
        Some((if res.tpe <:< tree.tpe then res else res.cast(tree.tpe.widen)).withSpan(tree.span))
      case _ => None

  /** coll.foldLeft(z)(f), where f calls nodes. */
  private def foldLeft(tree: Apply)(using Context): Option[Tree] = tree match
    case Apply(Apply(TypeApply(sel @ Select(coll, n), targs), z), f :: Nil) if n.toString == "foldLeft" && isStrictIterable(coll.tpe) && isAsyncArg(f, NoType) =>
      Some(wrap(coll, "seq")._1.select(n).appliedToTypeTrees(targs).appliedToArgs(z).appliedTo(f).withSpan(tree.span))
    case _ => None

  // Variants that take node functions

  private def isFunctionLike(p: Type)(using Context) = p.isInstanceOf[ExprType] || defn.isFunctionType(p)
  private def isNodeFunction(p: Type, c: Type)(using Context): Boolean =
    val args = p match { case ExprType(r) => r :: Nil; case _ if defn.isFunctionType(p) => p.dealias.argInfos; case _ => Nil }
    args.nonEmpty && c.typeSymbol.exists && {
      val k = c.dealias.typeSymbol.fullName.toString
      List("NodeFunction", "AsyncFunction").exists(n => k == s"optimus.platform.$n${args.size - 1}") && args.corresponds(c.dealias.argInfos)(_ =:= _) }

  private def nodeVariant(tree: Apply)(using Context): Option[Tree] =
    val (sel, targs, argss) = decompose(tree)
    val m = sel.symbol
    val always = has(m, "annotations.alwaysAutoAsyncArgs")
    select(sel) match
      case Some(Select(qual, _)) if m.exists && m.is(Method) && !m.isConstructor && !has(m, "annotations.closuresEnterGraph") && !m.maybeOwner.fullName.toString.startsWith("optimus.graph.PluginSupport")
          && !m.maybeOwner.fullName.toString.startsWith("org.scalatest.") =>
        val pss = m.paramSymss.filterNot(_.exists(_.isType))
        def types(s: Symbol) = qual.tpe.widen.memberInfo(s).appliedTo(targs.map(_.tpe)).paramInfoss
        def tparams(s: Symbol) = s.info match { case p: PolyType => p.paramNames.size; case _ => 0 }
        def lifted(p: Symbol) = has(p, "annotations.nodeLift")
        val asyncArgs = always || argss.flatten.zip(types(m).flatten).zip(pss.flatten).exists { case ((a, t), p) =>
          isFunctionLike(t) && !lifted(p) && !has(p, "annotations.closuresEnterGraph") && isAsyncArg(a, t) }
        if !asyncArgs then None
        else
          val ts = types(m)
          val variant = m.owner.info.decls.toList.find(c => c != m && c.is(Method) && (c.name == m.name || c.name.toString == m.name.toString + "$NF")
            && tparams(c) == tparams(m) && c.info.paramNamess.map(_.size) == m.info.paramNamess.map(_.size)
            && ts.flatten.zip(pss.flatten).corresponds(types(c).flatten.zip(c.paramSymss.filterNot(_.exists(_.isType)).flatten)) { case ((p, ps), (q, qs)) =>
              p =:= q && lifted(ps) == lifted(qs) || isNodeFunction(p, q) })
          if variant.isEmpty && always then report.error(s"no variant of ${m.showFullName} takes node functions", tree.srcPos)
          variant.map { c =>
            val cs = types(c)
            val as = argss.lazyZip(ts).lazyZip(cs).map((as, ps, qs) => as.lazyZip(ps).lazyZip(qs).map((a, p, q) => if p =:= q then a else asNode(a, p)).toList)
            as.foldLeft(qual.select(c).appliedToTypeTrees(targs): Tree)(_.appliedToArgs(_)).withSpan(tree.span) }
      case _ => None

  private def decompose(t: Tree): (Tree, List[Tree], List[List[Tree]]) = t match
    case Apply(f, as) => val (s, ts, ass) = decompose(f); (s, ts, ass :+ as)
    case TypeApply(f, ts) => (f, ts, Nil)
    case _ => (t, Nil, Nil)

  private def asNode(a: Tree, p: Type)(using Context): Tree =
    val module = requiredModule("optimus.platform.asNode")
    p match
      case ExprType(r) => ref(module).select("apply0".toTermName).appliedToType(r).appliedTo(a)
      case _ =>
        val ts = p.dealias.argInfos
        val lift = module.info.member(nme.apply).alternatives.map(_.symbol).find(_.info.stripPoly.firstParamTypes.head.argInfos.size == ts.size).get
        ref(module).select(lift).appliedToTypes(ts).appliedTo(a)

  override def prepareForApply(tree: Apply)(using Context): Context =
    val f = tree.fun.symbol
    if f.exists && ctx.property(Parallelizable).isEmpty && (has(f, "annotations.assumeParallelizableInClosure") || params(tree.fun).exists(has(_, "annotations.assumeParallelizableInClosure")))
    then ctx.fresh.setProperty(Parallelizable, ()) else ctx

  override def transformApply(tree: Apply)(using Context): Tree =
    // Only once all arguments are there.
    if tree.tpe.widen.isInstanceOf[MethodType] || has(tree.fun.symbol, "annotations.suppressAutoAsync") then tree
    else collectionCall(tree).orElse(foldLeft(tree)).orElse(nodeVariant(tree)).getOrElse(tree)

/** What the 2.13 component assumes to have no side effects. */
object SafeApis:
  val Immutable = "scala\\..*\\.immutable\\..*".r
  val methods = Set("toString", "compare", "getClass", "==", "!=", "equals", "unapply", "unapplySeq", "map", "flatMap")
  val methodsOf = Map("scala.Array" -> Set("apply"), "java.util.concurrent.ConcurrentHashMap" -> Set("get"), "java.util.Collection" -> Set("contains"), "scala.PartialFunction" -> Set("lift"))
  /** Classes, and prefixes of their names. */
  private val classes = Set("scala.collection.immutable", "scala.collection.Iterable", "scala.collection.Seq", "scala.collection.Map", "scala.collection.Set", "scala.collection.IndexedSeq",
    "scala.collection.SortedSet", "scala.collection.SortedMap", "scala.collection.SeqView", "scala.List", "scala.Seq", "scala.IndexedSeq", "scala.Vector", "scala.Iterable", "scala.IterableOnce",
    "scala.Traversable", "scala.TraversableOnce", "optimus.scala212.DefaultSeq", "scala.collection.JavaConversions", "scala.collection.JavaConverters", "scala.jdk.CollectionConverters",
    "scala.collection.IterableView", "scala.collection.TraversableOnce", "scala.collection.generic.FilterMonadic", "scala.Int", "scala.Long", "scala.Float", "scala.Double", "scala.Byte", "scala.Char",
    "scala.Boolean", "scala.BigDecimal", "scala.Predef", "scala.<repeated>", "scala.Throwable", "java.lang.Throwable", "scala.Any", "scala.StringContext", "scala.Tuple2", "scala.Tuple3", "scala.Tuple4",
    "scala.Tuple5", "scala.Tuple6", "scala.Tuple7", "scala.Option", "scala.Some", "scala.util.Right", "scala.math.package", "scala.math.BigDecimal", "scala.util.matching.Regex", "scala.xml.Node",
    "scala.xml.NodeSeq", "scala.xml.XML", "scala.xml.Elem", "scala.xml.Text", "scala.runtime.Tuple2Zipped", "scala.runtime.Tuple3Zipped", "scala.runtime.Tuple4Zipped", "scala.runtime.RichInt",
    "scala.reflect.ClassTag", "java.lang.Class", "scala.reflect.ManifestFactory", "java.lang.String", "java.lang.Double", "java.lang.Math", "optimus.ui.dsl", "optimus.dal.usage.projection",
    "optimus.platform.Tweak", "optimus.platform.AsyncInternals", "optimus.platform.OptAsync", "optimus.platform.AsyncBase", "optimus.platform.asyncPar", "optimus.platform.asyncSeq",
    "optimus.platform.CovariantSet", "msjava.slf4jutils.scalalog.Logger", "org.slf4j.Logger", "org.junit.Assert")
  def isSafeClass(name: String): Boolean = name.split('.').scanLeft("")((p, n) => if p.isEmpty then n else s"$p.$n").exists(classes)
