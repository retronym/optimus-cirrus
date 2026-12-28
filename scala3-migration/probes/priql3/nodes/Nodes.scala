package user
import java.util.concurrent.{ConcurrentHashMap, CountDownLatch, TimeUnit}
import optimus.platform._
import optimus.platform.relational._

/** Each arrival waits for a second one, which only comes if the scheduler runs the rows at the same time. */
object Meet {
  private val latches = new ConcurrentHashMap[String, CountDownLatch]
  def arrive(tag: String): Boolean = { val l = latches.computeIfAbsent(tag, _ => new CountDownLatch(2)); l.countDown(); l.await(1, TimeUnit.SECONDS) }
}
object Calc {
  @node def meet(tag: String, id: Int): Boolean = Meet.arrive(tag)
  @node def twice(i: Int): Int = i * 2
  @async def slow(i: Int): Int = twice(i) + 1
  @node def slow2(r: NodeMain.R): Int = twice(r.id)
}

object NodeMain {
  final case class R(id: Int, qty: Int)
  val rows: Query[R] = from(Seq(R(1, 10), R(2, 20), R(3, 5)))
  private def kind(l: Either[_, _]) = if (l == null) "tree only" else if (l.isLeft) "node" else "function"
  /** Whether each lambda became a node function, for every lambda in the query. */
  def kinds(q: Query[_]): String = {
    def go(e: tree.RelationElement): Seq[String] = e match {
      case m: tree.MethodElement => m.methodArgs.flatMap(a => go(a.param))
      case f: tree.FuncElement => f.callee match {
          case c: tree.ScalaLambdaCallee[_, _] => Seq(kind(c.lambda))
          case c: tree.ScalaLambdaCallee2[_, _, _] => Seq(kind(c.lambda))
          case _ => Nil }
      case _ => Nil
    }
    go(q.element).mkString(",")
  }
  def show(n: String, q: Query[_]): Unit = println(s"### $n\n${kinds(q)}\n  => ${try q.execute.mkString("; ") catch { case t: Throwable => "THROWS " + t }}")

  @entersGraph def run(): Unit = {
    show("map, concurrent", rows.map(r => Calc.meet("map", r.id)))
    show("filter, concurrent", rows.filter(r => Calc.meet("filter", r.id)))
    show("map, tuple", rows.map(r => (r.id, Calc.twice(r.qty))))
    show("async call", rows.map(r => Calc.slow(r.qty)))
    show("no node", rows.map(r => r.qty))
    show("node outside the lambda", { val x = Calc.twice(5); rows.filter(r => r.qty == x) })
    show("node, then none", rows.filter(r => Calc.twice(r.qty) > 15).map(r => r.id))
    show("nested query", rows.flatMap(r => rows.filter(s => Calc.twice(s.qty) == r.qty)))
    show("join", rows.innerJoin(rows).on((a, b) => Calc.twice(a.qty) == b.qty).map(p => p._1.id))
    show("method as a function", rows.map(Calc.slow2))
    show("sortBy", rows.sortBy(r => Calc.twice(r.qty)))
    show("groupBy", rows.groupBy(r => Calc.twice(r.qty)).map(g => g._1))
    println("### sum\n\n  => " + rows.sum(r => Calc.twice(r.qty)))
    println("### count\n\n  => " + rows.count(r => Calc.twice(r.qty) > 15))
    println("### max\n\n  => " + rows.max(r => Calc.twice(r.qty)))
  }
  def main(a: Array[String]): Unit = { EvaluationContext.initializeWithoutRuntime(); run() }
}
