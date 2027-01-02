package optimus.platform.relational.tree {
  trait TypeInfoImplicits { implicit inline def summon[T]: TypeInfo[T] = ${ optimus.platform.relational.TypeInfos.impl[T] } }
  trait MethodPositionImplicits { implicit inline def position: MethodPosition = ${ optimus.platform.relational.TypeInfos.pos } }
}
package optimus.platform {
  import optimus.platform.relational.tree._
  import scala.util.Try
  import scala.quoted.*
  trait Query[+T] extends QueryBase[T] {
    final inline def map[U](inline f: T => U)(implicit inline t: TypeInfo[U], inline pos: MethodPosition): Query[U] = ${ QM.map[T, U]('this, 'f, 't, 'pos) }
    final inline def flatMap[U](inline f: T => Query[U])(implicit inline t: TypeInfo[U], inline pos: MethodPosition): Query[U] = ${ QM.flatMap[T, U]('this, 'f, 't, 'pos) }
    final inline def filter(inline p: T => Boolean)(implicit inline pos: MethodPosition): Query[T] = ${ QM.filter[T]('this, 'p, 'pos) }
    final inline def withFilter(inline p: T => Boolean)(implicit inline pos: MethodPosition): Query[T] = ${ QM.withFilter[T]('this, 'p, 'pos) }
    final inline def groupBy[U](inline f: T => U)(implicit inline t: TypeInfo[U], inline pos: MethodPosition): Query[(U, Query[T])] = ${ QM.groupBy[T, U]('this, 'f, 't, 'pos) }
    final inline def average[U >: T](implicit avg: Avg[U]): avg.Result = QueryOps[T](this).average0[U](avg)
    final inline def average[U](inline f: T => U)(implicit avg: Avg[U]): avg.Result = QueryOps[T](this).average[U](QM.lambda1Inline[T, U](f))(avg)
    final def groupBy[K >: T](implicit k: TypeInfo[K]): Query[K] = this
  }
  class JoinQuery[+L, +R](val data: Seq[(L, R)], val src: Query[_], val op: String, val lam: Option[() => Try[LambdaElement]]) extends Query[(L, R)] {
    final inline def on(inline f: (L, R) => Boolean): JoinQuery[L, R] = ${ QM.on[L, R]('this, 'f) }
    def on(fields: Seq[String]): JoinQuery[L, R] = new JoinQuery(data, this, "ON_FIELDS" + fields, None)
  }
  object QM {
    import optimus.platform.relational.{LambdaReifier3, PostMacroRewriter}
    private def lam(f: Expr[Any])(using Quotes): Expr[Option[() => Try[LambdaElement]]] =
      LambdaReifier3.reifyOption(f) match {
        case Some(t) => '{ Some(() => Try(PostMacroRewriter.rewrite($t))) }
        case None    => '{ None }
      }
    inline def lambda1Inline[T, U](inline f: T => U): Lambda1[T, U] = ${ lambda1[T, U]('f) }
    def lambda1[T: Type, U: Type](f: Expr[T => U])(using Quotes): Expr[Lambda1[T, U]] =
      if (relational.NodeCalls.inBody(f)) '{ Lambda1.create[T, U](asNode[T, U]($f), ${ lam(f) }) } else '{ Lambda1.create[T, U]($f, ${ lam(f) }) }
    def map[T: Type, U: Type](q: Expr[Query[T]], f: Expr[T => U], t: Expr[TypeInfo[U]], pos: Expr[MethodPosition])(using Quotes): Expr[Query[U]] = '{ QueryOps[T]($q).map[U](${ lambda1(f) })($t, $pos) }
    def flatMap[T: Type, U: Type](q: Expr[Query[T]], f: Expr[T => Query[U]], t: Expr[TypeInfo[U]], pos: Expr[MethodPosition])(using Quotes): Expr[Query[U]] = '{ QueryOps[T]($q).flatMap[U](${ lambda1(f) })($t, $pos) }
    def filter[T: Type](q: Expr[Query[T]], f: Expr[T => Boolean], pos: Expr[MethodPosition])(using Quotes): Expr[Query[T]] = '{ QueryOps[T]($q).filter(${ lambda1(f) })($pos) }
    def withFilter[T: Type](q: Expr[Query[T]], f: Expr[T => Boolean], pos: Expr[MethodPosition])(using Quotes): Expr[Query[T]] = '{ QueryOps[T]($q).withFilter(${ lambda1(f) })($pos) }
    def groupBy[T: Type, U: Type](q: Expr[Query[T]], f: Expr[T => U], t: Expr[TypeInfo[U]], pos: Expr[MethodPosition])(using Quotes): Expr[Query[(U, Query[T])]] = '{ QueryOps[T]($q).groupBy[U](${ lambda1(f) })($t, $pos) }
    def on[L: Type, R: Type](q: Expr[JoinQuery[L, R]], f: Expr[(L, R) => Boolean])(using Quotes): Expr[JoinQuery[L, R]] =
      if (relational.NodeCalls.inBody(f)) '{ JoinQueryOps[L, R]($q).on(Lambda2.create[L, R, Boolean](asNode[L, R, Boolean]($f), ${ lam(f) })) }
      else '{ JoinQueryOps[L, R]($q).on(Lambda2.create[L, R, Boolean]($f, ${ lam(f) })) }
  }
}
