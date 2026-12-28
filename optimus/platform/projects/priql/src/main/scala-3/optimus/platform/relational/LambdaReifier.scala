/*
 * Morgan Stanley makes this available to you under the Apache License, Version 2.0 (the "License").
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0.
 * See the NOTICE file distributed with this work for additional information regarding copyright ownership.
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package optimus.platform.relational
import optimus.platform.relational.tree._
import scala.language.`3.4`
import scala.quoted.*

object TypeInfos {
  /** Drops singletons, constants, annotations and unions, which scalac's `t.tpe` handling (mkTypeInfo) never shows. */
  def norm(using Quotes)(t: quotes.reflect.TypeRepr): quotes.reflect.TypeRepr = {
    import quotes.reflect.*
    t.widenTermRefByName.dealias.widen.dealias match {
      case AnnotatedType(u, _) => norm(u)
      case ByNameType(u)       => norm(u)
      case OrType(a0, b0) =>
        val a = norm(a0); val b = norm(b0)
        if (a =:= b) a else a.baseClasses.find(c => b.baseClasses.contains(c)).map(c => a.baseType(c)).filter(l => b <:< l).getOrElse(TypeRepr.of[Any])
      case u => u
    }
  }
  /** What the 2.13 reifier's `typeInfo[t]` gives, from the macro that core already has. */
  def make(using Quotes)(t0: quotes.reflect.TypeRepr): Expr[TypeInfo[?]] = {
    import quotes.reflect.*
    // As in 2.13, an abstract type stands for its upper bound.
    def bound(t: TypeRepr): TypeRepr = {
      def abstracts(t: TypeRepr): List[Symbol] = t match {
        case AppliedType(c, as)                                                        => (c :: as).flatMap(abstracts)
        case AndType(a, b)                                                             => abstracts(a) ++ abstracts(b)
        case Refinement(p, _, _)                                                       => abstracts(p)
        case r: TypeRef if r.typeSymbol.isTypeParam || r.typeSymbol.isAbstractType     => List(r.typeSymbol)
        case _                                                                         => Nil
      }
      val params = abstracts(t).distinct
      if (params.isEmpty) t else bound(t.substituteTypes(params, params.map(p => p.tree match { case TypeDef(_, b: TypeBoundsTree) => b.hi.tpe; case _ => TypeRepr.of[Any] })))
    }
    norm(bound(norm(t0))) match {
      case t if t =:= TypeRepr.of[Any] || t =:= TypeRepr.of[Nothing] => '{ TypeInfo.ANY }
      case t if t =:= TypeRepr.of[Unit]                              => '{ TypeInfo.UNIT }
      case t => t.asType match { case '[x] => SummonMacro.impl[x] }
    }
  }
}

/** Scala 3 counterpart of LambdaReifier/AbstractLambdaReifier: normalise dotc trees to scalac's shapes (`IR`), then the same two passes. */
object LambdaReifier3 {
  def reifyOption(f: Expr[Any])(using Quotes): Option[Expr[LambdaElement]] = {
    import quotes.reflect.*
    val r = new LambdaReifier3
    val debug = sys.props.contains("priql.debug")
    if (debug) println("TREE " + f.asTerm.show(using Printer.TreeStructure))
    try Some(r.reifyExpr(f).asExprOf[LambdaElement])
    catch { case e: NotReified =>
      // Same message as RelationalAlarms.QUERY_NOT_REIFIED on 2.13, off by default there too.
      if (sys.props.contains("priql.warn")) report.info(s"Optimus: (101002) Query providers such as the DAL cannot translate this lambda, so it will run on the client. Cannot reify '${e.expr}': ${e.reason}", e.pos.asInstanceOf[Position])
      None
    }
  }
}
class NotReified(val pos: Any, val expr: String, val reason: String) extends RelationalUnsupportedException(s"$reason: $expr")

/** Whether a term calls a node directly. Closures and by-name arguments run later, so they do not count. */
object NodeCalls {
  private val annots = Set("optimus.platform.node", "optimus.platform.async")
  def in(using Quotes)(t: quotes.reflect.Term): Boolean = {
    import quotes.reflect.*
    def isAsync(s: Symbol) = s.isDefDef && s.annotations.exists(a => annots(a.tpe.typeSymbol.fullName))
    new TreeAccumulator[Boolean] {
      def foldTree(b: Boolean, t: Tree)(o: Symbol): Boolean = b || (t match {
        case Lambda(_, _) => false
        case t: Ref if isAsync(t.symbol) => true
        case Apply(f, as) => f.tpe.widen match {
          case MethodType(_, ps, _) => as.zip(ps).foldLeft(foldTree(b, f)(o)) { case (b, (a, p)) => p match { case ByNameType(_) => b; case _ => foldTree(b, a)(o) } }
          case _                    => foldOverTree(b, t)(o)
        }
        case _ => foldOverTree(b, t)(o)
      })
    }.foldTree(false, t)(Symbol.spliceOwner)
  }
  def inBody(using Quotes)(f: Expr[Any]): Boolean = {
    import quotes.reflect.*
    def go(t: Term): Boolean = t match { case Inlined(_, _, b) => go(b); case Lambda(_, b) => in(b); case Block(Nil, b) => go(b); case _ => false }
    enabled && go(f.asTerm)
  }
  /** The alternative to the plugin phase: the macro picks the variant itself. */
  def enabled = sys.props.get("priql.variant").contains("macro")
}
class LambdaReifier3(using val q: Quotes) {
  import q.reflect.*
  type RE = Expr[RelationElement]

  sealed abstract class IR { def orig: Term; def tpe: TypeRepr = orig.tpe; def sym: Symbol = Symbol.noSymbol }
  class Lam(val orig: Term, val ps: List[ValDef], val body: IR) extends IR
  class Call(val orig: Term, val fun: IR, val args: List[IR]) extends IR { override def sym = fun.sym }
  class TApp(val orig: Term, val fun: IR, val targs: List[TypeRepr]) extends IR { override def sym = fun.sym }
  class Sel(val orig: Term, val qual: IR, val name: String, override val sym: Symbol) extends IR
  class Id(val orig: Term, override val sym: Symbol) extends IR
  class ThisI(val orig: Term, override val sym: Symbol) extends IR
  class Lit(val orig: Term) extends IR
  class NewI(val orig: Term, val tpt: TypeRepr) extends IR
  class IfI(val orig: Term, val c: IR, val a: IR, val b: IR) extends IR
  class Typ(val orig: Term, val e: IR, val tpt: TypeRepr) extends IR
  class TupleMatch(val orig: Term, val scrut: IR, val binds: List[Option[Symbol]], val body: IR) extends IR
  class Anon(val orig: Term, val cls: Symbol, val members: List[(ValDef, IR)]) extends IR
  class Other(val orig: Term, val children: List[IR]) extends IR

  private def macroMethods(query: String) = Symbol.requiredClass(s"optimus.platform.${query}MacroMethods")
  // The macros of a query are declared in its parent, because each compiler has its own definitions of them
  private val querySyms = Set("Query", "GroupQuery", "JoinQuery").flatMap(q => List(Symbol.requiredClass("optimus.platform." + q), macroMethods(q)))
  private val opsSyms = Set(TypeRepr.of[GroupQueryOps[Any, Any]].typeSymbol, TypeRepr.of[QueryOps[Any]].typeSymbol, TypeRepr.of[JoinQueryOps[Any, Any]].typeSymbol)
  private val opsModules = Set(TypeRepr.of[QueryOps.type].termSymbol, TypeRepr.of[JoinQueryOps.type].termSymbol)
  private val collSyms = Set("scala.Option", "scala.collection.SetOps", "scala.collection.MapOps", "scala.collection.IterableOps", "scala.collection.IterableOnceOps").map(Symbol.requiredClass)
  private def isQueryMethod(s: Symbol) = s != Symbol.noSymbol && querySyms(s.owner)
  private def isOptionOrSeqOps(s: Symbol) = s != Symbol.noSymbol && (collSyms(s.owner) || s.allOverriddenSymbols.exists(o => collSyms(o.owner)))
  private def brief(s: String) = { val l = s.replaceAll("\\s+", " "); if (l.length > 120) l.take(117) + "..." else l }
  private def notReified(t: Term, reason: String) = new NotReified(t.pos, brief(scala.util.Try(t.show).getOrElse(t.getClass.getName)), reason)
  private def unsupported(t: IR) = throw notReified(t.orig, t.orig.getClass.getSimpleName + " is not supported")

  // ---- 1. normalise ----
  private def prefixTerm(p: TypeRepr): Option[Term] = p match {
    case ThisType(c)                             => Some(This(c.typeSymbol))
    case t: TermRef if t.termSymbol.flags.is(Flags.Module) => Some(Ref(t.termSymbol))
    case _                                       => None
  }
  private def subst(m: Map[Symbol, Term], t: Term): Term = if (m.isEmpty) t else new TreeMap {
    override def transformTerm(t: Term)(o: Symbol): Term = t match {
      case i: Ident if m.contains(i.symbol) => m(i.symbol)
      case _                                => super.transformTerm(t)(o)
    }
  }.transformTerm(t)(Symbol.spliceOwner)
  private def strip(t: Term): Term = t match { case Inlined(_, Nil, b) => strip(b); case Block(Nil, e) => strip(e); case Typed(e, _) if e.tpe =:= t.tpe => strip(e); case _ => t }

  /** Inline calls nested in the lambda are already expanded when the outer macro runs, and the original call is gone. Recognise `QueryOps(q).m(Lambda1.create(f, _))(implicits)`. */
  private def undo(t: Term): Option[IR] = {
    def split(t: Term, as: List[List[Term]]): (Term, List[List[Term]]) = strip(t) match { case Apply(f, a) => split(f, a :: as); case o => (o, as) }
    val (fun, argss) = split(t, Nil)
    val (sel, targs) = fun match { case TypeApply(s, ts) => (strip(s), ts.map(_.tpe)); case s => (s, Nil) }
    sel match {
      case Select(ops, name) if opsSyms(sel.symbol.owner) =>
        val (mk, List(List(prefix))) = split(ops, Nil): @unchecked
        val lams = argss.head.map(strip).collect { case l @ Apply(_, List(f, _)) if l.tpe.typeSymbol.name.startsWith("Lambda") => unNode(f) }
        val src = if (name == "aggregateByExplicit") "aggregateBy" else name
        val owner = sel.symbol.owner.name match {
          case "JoinQueryOps"  => macroMethods("JoinQuery")
          case "GroupQueryOps" => macroMethods("GroupQuery")
          case _               => macroMethods("Query")
        }
        val msym = owner.declaredMethod(src).filter(_.flags.is(Flags.Inline)).find(_.paramSymss.flatten.exists(p => p.isTerm && !p.flags.is(Flags.Implicit)) == lams.nonEmpty).get
        val s = new Sel(sel, norm(prefix), src, msym)
        val f = if (targs.isEmpty) s else new TApp(fun, s, targs)
        val c1 = if (lams.isEmpty) f else new Call(t, f, lams.map(norm))
        val imps = if (lams.isEmpty) argss.head else argss.drop(1).flatten
        Some(if (imps.isEmpty) c1 else new Call(t, c1, imps.map(norm)))
      case _ => None
    }
  }
  private def args(as: List[Term]): List[Term] = as.flatMap {
    case Typed(Repeated(es, _), _)               => es
    case Inlined(_, Nil, Typed(Repeated(es, _), _)) => es
    case NamedArg(_, v)                          => List(v)
    case a                                       => List(a)
  }
  def norm(t: Term): IR = t match {
    case Inlined(_, bs, b) =>
      val m = bs.foldLeft(Map.empty[Symbol, Term]) { case (m, v @ ValDef(_, _, Some(r))) => m + (v.symbol -> subst(m, r)); case (m, _) => m }
      val e = subst(m, b)
      undo(e).getOrElse(norm(e))
    case Lambda(ps, body)                  => new Lam(t, ps, norm(body))
    case Block(Nil, e)                     => norm(e)
    // Chained inline calls: the inliner's `val Query_this = prefix` proxies can come back as a Block.
    case Block(ss, e) if ss.forall { case v: ValDef => v.name.endsWith("_this") || v.name.contains("$proxy"); case _ => false } =>
      val m = ss.foldLeft(Map.empty[Symbol, Term]) { case (m, v: ValDef) => m + (v.symbol -> subst(m, v.rhs.get)); case (m, _) => m }
      val e1 = subst(m, e); undo(e1).getOrElse(norm(e1))
    case Block(List(c: ClassDef), _) if c.name.startsWith("$anon") && c.body.forall { case v: ValDef => v.rhs.isDefined; case _ => false } =>
      new Anon(t, c.symbol, c.body.collect { case v: ValDef => (v, norm(v.rhs.get)) })
    case Block(ss, e)                      => new Other(t, Nil)
    // structural selection: Selectable.selectDynamic("a").asInstanceOf[T]
    case TypeApply(Select(Apply(Select(q, "selectDynamic"), List(Literal(StringConstant(n)))), "asInstanceOf" | "$asInstanceOf$"), _) =>
      val q1 = strip(q) match { case Apply(f, List(x)) if f.symbol.name == "reflectiveSelectable" || f.symbol.name == "rowSelectable" => x; case x => x }
      new Sel(t, norm(q1), n, Symbol.noSymbol)
    // dotc widens primitives with Int.int2double(x), scalac with x.toDouble
    case Apply(f, List(a)) if widening(f.symbol) => new Sel(t, norm(a), "to" + f.symbol.name.split('2')(1).capitalize, f.symbol)
    case Apply(f, as)                      => new Call(t, norm(f), args(as).map(norm))
    case TypeApply(f, ts)                  => new TApp(t, norm(f), ts.map(_.tpe))
    case Select(q, n)                      => new Sel(t, norm(q), n, t.symbol)
    case i: Ident =>
      val viaPrefix = if (i.symbol.owner.isClassDef) i.tpe match { case TermRef(p, _) => prefixTerm(p); case _ => None } else None
      if (i.symbol.flags.is(Flags.Module)) new Id(t, i.symbol)
      else viaPrefix.fold(new Id(t, i.symbol): IR)(p => new Sel(t, norm(p), i.symbol.name, i.symbol))
    case This(_)                           => new ThisI(t, t.symbol)
    case Literal(_)                        => new Lit(t)
    case New(tpt)                          => new NewI(t, tpt.tpe)
    case If(c, a, b)                       => new IfI(t, norm(c), norm(a), norm(b))
    case Typed(e, tpt)                     => new Typ(t, norm(e), tpt.tpe)
    case Match(s, List(CaseDef(pat, None, body))) => tupleBinds(pat) match {
        case Some(bs) => new TupleMatch(t, norm(s), bs, norm(body))
        case None     => new Other(t, List(norm(s)))
      }
    case _ => new Other(t, Nil)
  }
  private def widening(s: Symbol) = s.name.matches("(byte|short|char|int|long|float)2(short|int|long|float|double)") && defn.ScalaPrimitiveValueClasses.exists(_.companionModule.moduleClass == s.owner)
  private def tupleBinds(p: Tree): Option[List[Option[Symbol]]] = p match {
    case TypedOrTest(u, _) => tupleBinds(u)
    case Unapply(f, _, pats) if defn.isTupleClass(f.symbol.owner.companionClass) || f.symbol.owner.name.startsWith("Tuple") =>
      val bs = pats.map { case b @ Bind(_, Wildcard()) => Some(Some(b.symbol)); case b @ Bind(_, Typed(Wildcard(), _)) => Some(Some(b.symbol)); case Wildcard() => Some(None); case _ => None }
      if (bs.forall(_.isDefined)) Some(bs.flatten) else None
    case _ => None
  }

  // ---- 2. constants: port of ConstantNominator ----
  private val candidates = new java.util.IdentityHashMap[IR, Unit]
  private def cand(t: IR) = t != null && candidates.containsKey(t)
  private class Nominator {
    var cannot = false
    var scope = Set.empty[Symbol]
    var callScope: Option[Symbol] = None
    var instCall: IR = null
    def refs(t: Tree): Boolean = new TreeAccumulator[Boolean] { def foldTree(b: Boolean, t: Tree)(o: Symbol) = b || (t match { case i: Ident if scope(i.symbol) => true; case _ => foldOverTree(b, t)(o) }) }.foldTree(false, t)(Symbol.spliceOwner)
    def in(ss: Iterable[Symbol])(f: => Unit) = { val (s, c) = (scope, callScope); scope ++= ss; f; scope = s; callScope = c }
    def call(s: Symbol, q: IR)(f: => Unit) = { val (a, b) = (callScope, instCall); callScope = Some(s); instCall = q; f; callScope = a; instCall = b }
    def remove(t: IR): Unit = if (candidates.containsKey(t)) { candidates.remove(t); t match { case a: TApp => remove(a.fun); case s: Sel if s.qual.isInstanceOf[NewI] => candidates.remove(s.qual); case _ => } }
    def traverse(t: IR): Unit = {
      val save = cannot; cannot = false
      t match {
        case l: Lam =>
          val eager = callScope.isEmpty || isQueryMethod(callScope.get) || (!cand(instCall) && isOptionOrSeqOps(callScope.get))
          if (eager || refs(l.orig)) in(l.ps.map(_.symbol)) { callScope = Some(Symbol.noSymbol); traverse(l.body) }
          if (eager) cannot = true
        case m: TupleMatch => traverse(m.scrut); in(m.binds.flatten)(traverse(m.body)); cannot = true
        case a: TApp       => call(a.fun.sym, a.fun)(traverse(a.fun)); if (cannot) remove(a.fun)
        case s: Sel        => call(s.sym, s.qual)(traverse(s.qual)); cannot |= isQueryMethod(s.sym)
        case c: Call =>
          val (f, argss) = flatten(c)
          call(c.sym, f) { traverse(f); argss.flatten.foreach(traverse) }
          if (argss.flatten.exists(!cand(_))) remove(f)
        case i: Id    => cannot = scope(i.sym)
        case i: IfI   => traverse(i.c); traverse(i.a); traverse(i.b)
        case y: Typ   => traverse(y.e)
        case a: Anon  => if (refs(a.orig)) { in(a.cls :: a.members.map(_._1.symbol)) { callScope = Some(Symbol.noSymbol); a.members.foreach(m => traverse(m._2)) }; cannot = true }
        case o: Other => cannot = refs(o.orig)
        case h: ThisI => cannot = scope(h.sym)
        case _: Lit | _: NewI =>
      }
      if (!cannot) candidates.put(t, ())
      cannot |= save
    }
  }
  private def flatten(c: Call): (IR, List[List[IR]]) = c.fun match { case f: Call => val (g, as) = flatten(f); (g, as :+ c.args); case f => (f, List(c.args)) }

  // ---- 3. port of Convertor ----
  import BinaryExpressionType as B
  private val binaryOps: Map[String, Expr[B.Value]] = Map("equals" -> '{ B.EQ }, "$eq$eq" -> '{ B.EQ }, "$bang$eq" -> '{ B.NE }, "$greater" -> '{ B.GT }, "$greater$eq" -> '{ B.GE }, "$less" -> '{ B.LT },
    "$less$eq" -> '{ B.LE }, "$bar$bar" -> '{ B.BOOLOR }, "$amp$amp" -> '{ B.BOOLAND }, "contains" -> '{ B.ITEM_IS_IN }, "$plus" -> '{ B.PLUS }, "$minus" -> '{ B.MINUS }, "$times" -> '{ B.MUL }, "$div" -> '{ B.DIV }, "$percent" -> '{ B.MODULO })
  private def ti(t: TypeRepr) = TypeInfos.make(t)
  private def enc(n: String) = scala.reflect.NameTransformer.encode(n)
  def reifyExpr(f: Expr[Any]): RE = reify(f.asTerm)
  def reify(t: Term): RE = {
    val ir = norm(t); new Nominator().traverse(ir)
    if (cand(ir)) throw notReified(t, "it is a function value, not a function literal")
    conv(ir)(using Map.empty)
  }
  private def isAugment(t: IR) = t match { case s: Sel => s.name == "augmentString" && s.sym.owner == defn.PredefModule.moduleClass; case _ => false }
  private def isModule(t: IR) = t match { case i: Id => i.sym.flags.is(Flags.Module); case s: Sel => s.sym.flags.is(Flags.Module); case _ => false }
  private def isBoolean(t: IR) = TypeInfos.norm(t.tpe) =:= TypeRepr.of[Boolean]

  private val reifiedAnnotation = Symbol.requiredClass("optimus.platform.annotations.internal._reified")
  private def meta(sym: Symbol, qual: TypeRepr): Expr[Map[String, Any]] = {
    // The entity plugin keeps the body of a @reified def in the companion, and the query uses it in place of the call.
    if (sym.hasAnnotation(reifiedAnnotation)) {
      val body = Select.unique(Ref(sym.owner.companionModule), sym.name + "$reified").asExprOf[Any]
      '{ Map[String, Any]((${ Expr(AbstractLambdaReifier.ReifiedTarget) }, $body)) }
    } else if (isOptionOrSeqOps(sym) && TypeInfos.norm(qual).typeSymbol.methodMember(sym.name).sizeIs > 1)
      '{ Map[String, Any]((${ Expr(AbstractLambdaReifier.OverloadSignature) }, ${ Expr(descriptor(sym)) })) }
    else '{ Map.empty[String, Any] }
  }
  private def descriptor(s: Symbol): String = {
    def d(n: String): String = n match {
      case a if a.endsWith("[]") => "[" + d(a.stripSuffix("[]"))
      case "scala.Int" => "I"; case "scala.Boolean" => "Z"; case "scala.Long" => "J"; case "scala.Double" => "D"; case "scala.Float" => "F"
      case "scala.Short" => "S"; case "scala.Byte" => "B"; case "scala.Char" => "C"; case "scala.Unit" => "V"
      case c => "L" + c.replace('.', '/') + ";"
    }
    val sig = s.signature
    sig.paramSigs.collect { case p: String => d(p) }.mkString("(", "", ")") + d(sig.resultSig)
  }
  private def byName(p: Option[TypeRepr]) = p.exists { case _: ByNameType => true; case _ => false }

  private def conv(t: IR)(using env: Map[Symbol, RE]): RE = if (cand(t)) constant(t) else t match {
    case l: Lam => lambda(l.ps, l.body)
    case m: TupleMatch =>
      val t0 = ti(m.scrut.tpe); val args = TypeInfos.norm(m.scrut.tpe).typeArgs
      let[RelationElement, RelationElement]("x", conv(m.scrut)) { x =>
        val fields = m.binds.zipWithIndex.collect { case (Some(b), i) => b -> '{ ElementFactory.makeMemberAccess($x, new RuntimeFieldDescriptor($t0, ${ Expr(s"_${i + 1}") }, ${ ti(args(i)) })) } }
        conv(m.body)(using env ++ fields)
      }
    case i: IfI => '{ ElementFactory.condition(${ conv(i.c) }, ${ conv(i.a) }, ${ conv(i.b) }, ${ ti(t.tpe) }) }
    case c: Call => call(c)
    case i: Id if env.contains(i.sym) => env(i.sym)
    case s: Sel if env.contains(s.sym) => env(s.sym)
    case a: Anon =>
      // the anonymous class's own type has lost its members in Scala 3, so rebuild the refinement from its vals
      val aTpe = a.members.foldLeft(TypeRepr.of[AnyRef])((p, m) => Refinement(p, m._1.name, m._1.tpt.tpe))
      def go(ms: List[(ValDef, IR)], done: List[RE], env: Map[Symbol, RE]): RE = ms match {
        case Nil => 
          val ms = Expr.ofList(a.members.map((v, _) => '{ new RuntimeFieldDescriptor(${ ti(aTpe) }, ${ Expr(v.name) }, ${ ti(v.tpt.tpe) }) }))
          '{ ElementFactory.makeNew(new RuntimeConstructorDescriptor(${ ti(aTpe) }), ${ Expr.ofList(done.reverse) }, $ms) }
        case (v, r) :: rest => let[RelationElement, RelationElement]("e", conv(r)(using env))(e => go(rest, e :: done, env + (v.symbol -> e)))
      }
      go(a.members, Nil, env)
    case s: Sel =>
      val inst = conv(s.qual)
      if (isQueryMethod(s.sym)) '{ ElementFactory.call($inst, new RuntimeMethodDescriptor(${ ti(s.qual.tpe) }, ${ Expr(enc(s.name)) }, ${ ti(t.tpe) }), Nil) }
      else if (s.name == "unary_!" && isBoolean(t)) '{ ElementFactory.equal($inst, ElementFactory.constant(false, TypeInfo.BOOLEAN)) }
      else '{ ElementFactory.makeMemberAccess($inst, new RuntimeFieldDescriptor(${ ti(s.qual.tpe) }, ${ Expr(enc(s.name)) }, ${ ti(t.tpe) }, ${ meta(s.sym, s.qual.tpe) })) }
    case a: TApp => a.fun match {
        case s: Sel if s.name == "asInstanceOf" => if (s.qual.tpe.widen =:= t.tpe) conv(s.qual) else '{ ElementFactory.convert(${ conv(s.qual) }, ${ ti(t.tpe) }) }
        case s: Sel if s.name == "isInstanceOf" => if (s.qual.tpe <:< a.targs.head) '{ ElementFactory.constant(true, TypeInfo.BOOLEAN) } else '{ ElementFactory.typeIs(${ conv(s.qual) }, ${ ti(a.targs.head) }) }
        case _ => unsupported(t)
      }
    case y: Typ if TypeInfos.norm(y.e.tpe) =:= TypeInfos.norm(y.tpt) => conv(y.e)
    case _ => unsupported(t)
  }
  private def unNode(t: Term): Term = strip(t) match { case Apply(f, List(g)) if f.symbol.owner == TypeRepr.of[optimus.platform.asNode.type].typeSymbol => g; case _ => t }
  private def constant(t: IR): RE = {
    val e = t match { case c: Call if isAugment(c.fun) => c.args.head; case _ => t }
    if (NodeCalls.enabled && NodeCalls.in(e.orig)) '{ AsyncValueHolder.constant$NF(optimus.platform.asNode(() => ${ e.orig.asExpr }), ${ ti(e.tpe) }) }
    else '{ AsyncValueHolder.constant(() => ${ e.orig.asExpr }, ${ ti(e.tpe) }) }
  }
  /** Binds a value for code that conv makes. Quotes can't do that: conv makes all of its code outside their splices. */
  private def let[A: Type, B: Type](name: String, value: Expr[A])(body: Expr[A] => Expr[B]): Expr[B] = {
    val v = Symbol.newVal(Symbol.spliceOwner, name, TypeRepr.of[A], Flags.EmptyFlags, Symbol.noSymbol)
    Block(List(ValDef(v, Some(value.asTerm.changeOwner(v)))), body(Ref(v).asExprOf[A]).asTerm).asExprOf[B]
  }
  private def lambda(ps: List[ValDef], body: IR)(using env: Map[Symbol, RE]): Expr[LambdaElement] = {
    def go(rest: List[ValDef], done: List[Expr[ParameterElement]], env: Map[Symbol, RE]): Expr[LambdaElement] = rest match {
      case Nil     => '{ ElementFactory.lambda(${ conv(body)(using env) }, ${ Expr.ofList(done.reverse) }) }
      case p :: ps => let[ParameterElement, LambdaElement]("pe", '{ ElementFactory.parameter(${ Expr(p.name) }, ${ ti(p.tpt.tpe) }) })(pe => go(ps, pe :: done, env + (p.symbol -> pe)))
    }
    go(ps, Nil, env)
  }
  private def call(c: Call)(using env: Map[Symbol, RE]): RE = c.fun match {
    case s: Sel if c.args.size == 1 && binaryOps.contains(enc(s.name)) =>
      val op = enc(s.name); val arg = conv(c.args.head); val qual = conv(s.qual)
      op match {
        case "contains"  => '{ ElementFactory.makeBinary(B.ITEM_IS_IN, $arg, $qual) }
        case "$bar$bar"  => '{ ElementFactoryEx.orElse($qual, $arg) }
        case "$amp$amp"  => '{ ElementFactoryEx.andAlso($qual, $arg) }
        case _           => '{ ElementFactory.makeBinary(${ binaryOps(op) }, $qual, $arg, new RuntimeMethodDescriptor(${ ti(s.qual.tpe) }, ${ Expr(op) }, ${ ti(c.tpe) })) }
      }
    case s if isAugment(s) => conv(c.args.head)
    case a: TApp if c.args.size == 1 && a.targs.size == 1 && isBoolean(c) && a.fun.isInstanceOf[Sel] && a.fun.asInstanceOf[Sel].name == "contains" =>
      '{ ElementFactory.makeBinary(B.ITEM_IS_IN, ${ conv(c.args.head) }, ${ conv(a.fun.asInstanceOf[Sel].qual) }) }
    case _ =>
      val (f, argss) = flatten(c)
      def params(t: TypeRepr): List[List[TypeRepr]] = t match { case PolyType(_, _, r) => params(r); case MethodType(_, ps, r) => ps :: params(r); case _ => Nil }
      val sel0 = f match { case a: TApp => a.fun; case x => x }
      val pss = sel0 match { case s: Sel => params(s.qual.tpe.memberType(s.sym)); case _ => Nil }
      val conved = argss.zipWithIndex.map { (as, i) => val ps = pss.lift(i).getOrElse(Nil); as.zipWithIndex.map { (a, j) => if (byName(ps.lift(j).orElse(ps.lastOption)) && !a.isInstanceOf[Lam]) lambda(Nil, a) else conv(a) } }
      val elems: Expr[List[RelationElement]] = conved match {
        case List(as) => Expr.ofList(as)
        case ass      => Expr.ofList(ass.map(as => '{ new ExpressionListElement(${ Expr.ofList(as) }, TypeInfo.ANY) }))
      }
      sel0 match {
        case s: Sel if s.qual.isInstanceOf[NewI] => '{ ElementFactory.makeNew(new RuntimeConstructorDescriptor(${ ti(s.qual.asInstanceOf[NewI].tpt) }), $elems, Nil) }
        case s: Sel =>
          val inst: RE = if (isModule(s.qual)) '{ null } else conv(s.qual)
          val targs = f match { case a: TApp => a.targs; case _ => Nil }
          '{ ElementFactory.call($inst, new RuntimeMethodDescriptor(${ ti(s.qual.tpe) }, ${ Expr(enc(s.name)) }, ${ ti(c.tpe) }, ${ Expr.ofList(targs.map(ti)) }, metadata = ${ meta(s.sym, s.qual.tpe) }), $elems) }
        case _ => unsupported(c)
      }
  }
}
