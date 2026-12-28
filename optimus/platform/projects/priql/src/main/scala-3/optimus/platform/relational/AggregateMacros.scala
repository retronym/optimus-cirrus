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

import optimus.platform._
import optimus.platform.relational.aggregation._
import optimus.platform.relational.tree._
import scala.language.`3.4`
import scala.quoted.*

/** Port of MacrosHelper: aggregation rules found by implicit search, or made from the members of a type. */
object AggregateMacros {
  private val ignored = Set("hashCode", "toString", "productIterator", "productElements", "productElementNames", "getClass", "productPrefix", "productArity", "isInstanceOf", "asInstanceOf") ++
    List(classOf[storable.Entity], classOf[Object]).flatMap(_.getMethods).map(_.getName)

  def byImplicit[T: Type, K: Type, V: Type, A: Type](q: Expr[Query[T]], k: Expr[TypeInfo[K]], v: Expr[TypeInfo[V]], a: Expr[TypeInfo[A]], pos: Expr[MethodPosition])(using Quotes): Expr[Query[K & A]] = {
    import quotes.reflect.*
    QM.assertNotFinalImpl[A]; QM.assertNotFinalImpl[K]
    def parts(t: TypeRepr): List[TypeRepr] = t.dealias match { case AndType(l, r) => parts(l) ++ parts(r); case o => List(o) }
    val (vs, as) = (parts(TypeRepr.of[V]), parts(TypeRepr.of[A]))
    if (vs.size != as.size) report.errorAndAbort("the number of trait or class combining GroupValueType and AggregateType should be the same")
    val fs = vs.zip(as).map { (v, a) => (v.asType, a.asType) match { case ('[x], '[y]) =>
      Expr.summon[NodeFunction1[Query[x], y]].getOrElse {
        if (v =:= a) '{ asNode.apply[Query[x], x]((q: Query[x]) => ${ rules[x](quotes.reflect.Symbol.spliceOwner, 'q, Map.empty, Nil).asExprOf[x] }) }
        else report.errorAndAbort(s"groupValue type ${v.show} is not equal to aggregate type ${a.show} and macro could not find implicit NodeFunction value.")
      }
    } }
    val ts = as.map(TypeInfos.make(_))
    '{ QueryOps[T]($q).aggregateByImplicit[K, V, A](${ Expr.ofList(fs) }, ${ Expr.ofList(ts) })($k, $v, $a, $pos) }
  }

  /** `(q: Query[T]) => { stats; new { def field = .. } }`: the given fields, and the default rule for the rest. */
  def custom[T: Type](f: Expr[Query[T] => AnyRef])(using Quotes): Expr[NodeFunction1[Query[T], T]] = {
    import quotes.reflect.*
    def bad() = report.errorAndAbort("customAggregate is called incorrectly, the right format should be customAggregate { (q: Query[Type]) => ...; new { def fieldOneInType = q.aggregateOperatorOne(_.fieldOneInType);  def fieldTwoInType = q.aggregateOperatorTwo(_.fieldTwoInType); ... } }")
    def strip(t: Term): Term = t match { case Inlined(_, Nil, b) => strip(b); case Block(Nil, b) => strip(b); case Typed(b, _) => strip(b); case _ => t }
    def anon(t: Term): (List[Statement], ClassDef) = strip(t) match {
      case Block(List(c: ClassDef), _) if c.name.startsWith("$anon") => (Nil, c)
      case Block(ss, e) => val (more, c) = anon(e); (ss ++ more, c)
      case _ => bad()
    }
    strip(f.asTerm) match {
      // Only the body is replaced: types in it can refer to the lambda's own parameter.
      case Block(List(d @ DefDef(_, List(TermParamClause(List(p))), _, Some(body))), c: Closure) =>
        val (stats, cls) = anon(body)
        val own = cls.body.collect { case d: DefDef if d.rhs.isDefined && d.symbol != cls.symbol.primaryConstructor => d.name -> d.rhs.get; case v: ValDef if v.rhs.isDefined => v.name -> v.rhs.get }.toMap
        val row = rules[T](d.symbol, Ref(p.symbol).asExprOf[Query[T]], own, stats)
        val fn = Block(List(DefDef.copy(d)(d.name, d.paramss, d.returnTpt, Some(row))), c).asExprOf[Query[T] => AnyRef]
        '{ asNode.apply[Query[T], T]($fn.asInstanceOf[Query[T] => T]) }
      case _ => bad()
    }
  }

  private def rules[T: Type](using q0: Quotes)(owner: q0.reflect.Symbol, q: Expr[Query[T]], own: Map[String, q0.reflect.Term], stats: List[q0.reflect.Statement]): q0.reflect.Term = {
    import q0.reflect.*
    val tpe = TypeRepr.of[T]; val cls = tpe.typeSymbol
    val fields = (cls.methodMembers ++ cls.fieldMembers).filter(m => m.owner != defn.AnyClass && m.owner != defn.ObjectClass && !m.flags.is(Flags.Private) && !m.flags.is(Flags.Protected) && m.paramSymss.isEmpty && !m.name.contains("$") && !ignored.exists(m.name.contains(_))).distinctBy(_.name)
    def result(m: Symbol) = tpe.memberType(m) match { case ByNameType(r) => r; case r => r.widen }
      val vals = fields.map { m =>
        val v = Symbol.newVal(owner, m.name + "0", result(m), Flags.EmptyFlags, Symbol.noSymbol)
        val rhs = own.get(m.name).getOrElse(aggregate[T](q, m.name, result(m)))
        (m, v, ValDef(v, Some(rhs.changeOwner(v))))
      }
      val sup = TypeTree.of[T]; val isTrait = cls.flags.is(Flags.Trait)
      val c = Symbol.newClass(owner, "$anon", List(TypeRepr.of[Object], tpe).drop(if (isTrait) 0 else 1),
        c => fields.map(m => Symbol.newMethod(c, m.name, ByNameType(result(m)), Flags.Override, Symbol.noSymbol)), None)
      val body = vals.map((m, v, _) => DefDef(c.declaredMethod(m.name).head, _ => Some(Ref(v))))
      val superCall = if (isTrait) List(TypeTree.of[Object], sup) else List(New(sup).select(cls.primaryConstructor).appliedToNone)
      val inst = Typed(New(TypeIdent(c)).select(c.primaryConstructor).appliedToNone, sup)
      Block(stats ++ vals.map(_._3) ++ List(ClassDef(c, superCall, body)), inst)
  }

  /** The default rule: concatenate strings, sum numbers, and the same inside Option. */
  private def aggregate[T: Type](using Quotes)(q: Expr[Query[T]], name: String, tpe: quotes.reflect.TypeRepr): quotes.reflect.Term = {
    import quotes.reflect.*
    def base(t: TypeRepr): TypeRepr = if (t <:< TypeRepr.of[Option[Any]]) base(t.typeArgs.head) else t
    def string(t: TypeRepr): Expr[Aggregator[?]] =
      if (t <:< TypeRepr.of[Option[Any]]) t.typeArgs.head.asType match { case '[i] => '{ Aggregator.Option[i](${ string(t.typeArgs.head) }.asInstanceOf[Aggregator[i]]) } }
      else '{ Aggregator.StringAggregator }
    tpe.asType match { case '[r] =>
      val f = '{ (x: T) => ${ Select.unique('{ x }.asTerm, name).asExprOf[r] } }
      val lam = QM.lambda1Impl[T, r](f)
      if (base(tpe) =:= TypeRepr.of[String]) {
        val (rule, info) = (string(tpe), TypeInfos.make(tpe))
        '{ QueryOps[T]($q).aggregate[r]($lam, $rule.asInstanceOf[Aggregator[r]])($info.asInstanceOf[TypeInfo[r]]).asInstanceOf[r] }.asTerm
      }
      else {
        val s = Expr.summon[Sum[r]].getOrElse(report.errorAndAbort(s"field name $name doesn't have implicit value for Numeric[${tpe.show}]"))
        '{ QueryOps[T]($q).sum[r]($lam)($s) }.asTerm
      }
    }
  }
}
