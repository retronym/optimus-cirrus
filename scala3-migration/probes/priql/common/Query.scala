package optimus.platform.relational {
  import optimus.platform.relational.tree._
  class RelationalUnsupportedException(m: String) extends RuntimeException(m)
  final case class AsyncValueHolder[T](f: () => T) { def evaluateSync: T = f() }
  object AsyncValueHolder {
    def constant$NF[R](f: optimus.platform.NodeFunction0[R], t: TypeInfo[_]): ConstValueElement = ElementFactory.constant(AsyncValueHolder(() => f()), t)
    // always deferred, like constant$NF in the real one
    def constant[R](f: () => R, t: TypeInfo[_]): ConstValueElement = ElementFactory.constant(AsyncValueHolder(f), t)
  }
  // Real macros call PostMacroRewriter here; it is runtime code shared by both compilers.
  object PostMacroRewriter { def rewrite(l: LambdaElement): LambdaElement = l }
}
package optimus.platform {
  import optimus.platform.relational.tree._
  import scala.util.Try
  class node extends scala.annotation.StaticAnnotation
  class async extends scala.annotation.StaticAnnotation
  class entity extends scala.annotation.StaticAnnotation
  // Stand-ins: in the real asNode the plugin turns the body into a node. Here it is run directly.
  trait NodeFunction0[+R] { def apply(): R }
  trait NodeFunction1[-T, +R] { def apply(t: T): R }
  trait NodeFunction2[-T, -U, +R] { def apply(t: T, u: U): R }
  object asNode {
    def apply[R](f: () => R): NodeFunction0[R] = new NodeFunction0[R] { def apply() = f() }
    def apply[T, R](f: T => R): NodeFunction1[T, R] = new NodeFunction1[T, R] { def apply(t: T) = f(t) }
    def apply[T, U, R](f: (T, U) => R): NodeFunction2[T, U, R] = new NodeFunction2[T, U, R] { def apply(t: T, u: U) = f(t, u) }
  }
  // As in the real QueryProvider.scala, the async variant is an overload of create.
  final case class Lambda1[-T, +R](func: Option[T => R], nodeFunc: Option[NodeFunction1[T, R]], lambda: Option[() => Try[LambdaElement]]) {
    def run(t: T): R = func.fold(nodeFunc.get(t))(_(t))
  }
  object Lambda1 {
    def create[T, R](f: T => R, l: Option[() => Try[LambdaElement]]): Lambda1[T, R] = Lambda1(Some(f), None, l)
    def create[T, R](f: NodeFunction1[T, R], l: Option[() => Try[LambdaElement]]): Lambda1[T, R] = Lambda1(None, Some(f), l)
  }
  final case class Lambda2[-T, -U, +R](func: Option[(T, U) => R], nodeFunc: Option[NodeFunction2[T, U, R]], lambda: Option[() => Try[LambdaElement]]) {
    def run(t: T, u: U): R = func.fold(nodeFunc.get(t, u))(_(t, u))
  }
  object Lambda2 {
    def create[T, U, R](f: (T, U) => R, l: Option[() => Try[LambdaElement]]): Lambda2[T, U, R] = Lambda2(Some(f), None, l)
    def create[T, U, R](f: NodeFunction2[T, U, R], l: Option[() => Try[LambdaElement]]): Lambda2[T, U, R] = Lambda2(None, Some(f), l)
  }

  class Avg[T](f: Seq[T] => Double) { type Result = Double; def apply(s: Seq[T]): Result = f(s) }
  object Avg { implicit val int: Avg[Int] = new Avg[Int](s => s.sum.toDouble / s.size) }

  // Query and JoinQuery themselves are declared in scala-2.13/ and scala-3/: the real reifier tests `owner eq QuerySym`,
  // so the macro members have to be declared in Query and not in a parent trait.
  trait QueryBase[+T] { this: Query[T] =>
    def op: String; def src: Query[_]; def lam: Option[() => Try[LambdaElement]]; def data: Seq[T]; def info: String = ""
    final def permitTableScan: Query[T] = this
    final def execute: Seq[T] = data
    def innerJoin[U](r: Query[U]): JoinQuery[T, U] = new JoinQuery[T, U](for (a <- data; b <- r.data) yield (a, b), this, "INNER_JOIN", None)
    def explain: String = {
      val s = if (src == null) "" else src.explain + "\n"
      val l = lam match {
        case None => if (src == null || op == "INNER_JOIN" || op.startsWith("ON_FIELDS")) "" else "\n    NOT REIFIED"
        case Some(f) => "\n" + f().fold(e => "    FAILED " + e, l => new Printer().apply(l, "    "))
      }
      s + op + info + l
    }
  }
  class QueryImpl[T](val op: String, val src: Query[_], val data: Seq[T], val lam: Option[() => Try[LambdaElement]], override val info: String = "") extends Query[T]
  class QueryOps[T](q: Query[T]) {
    def map[U](f: Lambda1[T, U])(implicit t: TypeInfo[U], pos: MethodPosition): Query[U] = new QueryImpl[U]("OUTPUT", q, q.data.map(f.run), f.lambda, " : " + t)
    def flatMap[U](f: Lambda1[T, Query[U]])(implicit t: TypeInfo[U], pos: MethodPosition): Query[U] = new QueryImpl[U]("FLATMAP", q, q.data.flatMap(x => f.run(x).data), f.lambda, " : " + t)
    def filter(f: Lambda1[T, Boolean])(implicit pos: MethodPosition): Query[T] = new QueryImpl[T]("WHERE", q, q.data.filter(f.run), f.lambda)
    def withFilter(f: Lambda1[T, Boolean])(implicit pos: MethodPosition): Query[T] = filter(f)
    def groupBy[U](f: Lambda1[T, U])(implicit t: TypeInfo[U], pos: MethodPosition): Query[(U, Query[T])] =
      new QueryImpl[(U, Query[T])]("GROUP_BY", q, q.data.groupBy(f.run).toSeq.sortBy(_._1.toString).map { case (k, v) => (k, new QueryImpl[T]("GROUP", null, v, None)) }, f.lambda, " : " + t)
    def average[U](f: Lambda1[T, U])(implicit avg: Avg[U]): avg.Result = { QueryState.lastAggregate = f.lambda; avg(q.data.map(f.run)) }
    def average0[U >: T](implicit avg: Avg[U]): avg.Result = avg(q.data)
  }
  object QueryOps { def apply[T](q: Query[T]): QueryOps[T] = new QueryOps(q) }
  class JoinQueryOps[L, R](q: JoinQuery[L, R]) {
    def on(f: Lambda2[L, R, Boolean]): JoinQuery[L, R] = new JoinQuery(q.data.filter((f.run _).tupled), q, "ON", f.lambda)
  }
  object JoinQueryOps { def apply[L, R](q: JoinQuery[L, R]): JoinQueryOps[L, R] = new JoinQueryOps(q) }
  object QueryState { var lastAggregate: Option[() => Try[LambdaElement]] = None }
  trait GroupQuery[T, U] // named by the real LambdaReifier
}
package object optimusapi {
  def from[T](xs: Seq[T]): optimus.platform.Query[T] = new optimus.platform.QueryImpl[T]("SRC", null, xs, None)
}
