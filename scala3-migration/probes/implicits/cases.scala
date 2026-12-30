package cases
import scala.language.implicitConversions

object A { implicit val ord: Ordering[String] = Ordering.fromLessThan(_ > _) }
object B { implicit val ord: Ordering[String] = Ordering.fromLessThan(_ < _) }
class Rich(val s: String) { def shout: String = s; def by(implicit o: Ordering[String]): String = s }
object Conv { implicit def rich(s: String): Rich = new Rich(s) }
class Ops { implicit class Loud(s: String) { def loud: String = s } }

trait Show[-T]; object Show { implicit def rows[R](implicit t: Row[R]): Show[Iterable[R]] = null }
trait Row[T]; object Row { implicit def row[T]: Row[T] = null }
trait Sink[-T]; class LowSink { implicit val any: Sink[Any] = null }; object Sink { implicit val any: Sink[Any] = null; implicit val str: Sink[String] = null }
trait Animal; trait Dog extends Animal

object Same {
  def f(xs: List[String]) = { import A._; xs.sorted }
  def g(xs: List[String]) = { import B._; xs.sorted }
  def explicitly(xs: List[String]) = xs.sorted(A.ord)
  def view = { import Conv._; "x".shout }
  def viewAndArg = { import Conv._, A._; "x".by }
  def explicitView = Conv.rich("x").shout
  def instance(ops: Ops) = { import ops._; "x".loud }
  def bound[T: Ordering](xs: List[T]) = xs.max
  def tag[T: scala.reflect.ClassTag](xs: List[T]) = xs.toArray
  def tuple(xs: List[(Int, String)]) = xs.sorted
  def loop(xs: List[(String, Int)]) = for ((a, b) <- xs; c <- a) yield c -> b
  def map(m: Map[Int, String]) = m.map { case (k, v) => v -> k }.toSeq.sortBy(_._1)
  def spec(x: Int) = 1.max(x)
}
object Differ {
  def sink = implicitly[Sink[String]]                    // the most general instance on 2.13, the most specific on Scala 3
  def nested(implicit outer: Dog) = { def in(implicit inner: Animal) = implicitly[Animal]; in }   // the most specific, the nearest
  def show[T](t: T)(implicit s: Show[T]) = s
  def rows(xs: List[String]) = show(xs)                  // Row[String], Row[Any]
}
object Same2 {
  var v = 1
  def assign() = { v = 2; v += 1; this.v = 3 }
  def fors(xs: List[(Int, Int)], ys: List[Int]) = for { (a, b) <- xs; c = a + b; if c > 1; y <- ys } yield c + y
  def partial: PartialFunction[Any, Int] = { case Some(x: Int) if x.toString.length > 1 => x + 1 }
  def list(xs: List[Int]) = xs match { case a :: b :: _ => a :: xs; case List(a) => List(a); case _ => Nil }
  def text(a: Int) = s"a$a" + a + new String("b").length
  def constant = 1 + 2
  def widened(i: Int, l: Long): Double = { val a: Long = i; val b: Double = 1; math.max(i, l) + a * i + b }
  def literals = List(1, 2.5)
  def explicitly(i: Int) = i.toLong
}
object Differ2 {
  def over(x: Double) = "double"; def over(x: Any) = "any"
  def branch(c: Boolean, i: Int, d: Double) = if (c) i else d         // Double on 2.13. Scala 3 keeps the Int
  def elements(i: Int, d: Double) = List(i, d)
  def overloaded(c: Boolean, i: Int, d: Double) = { val x = if (c) i else d; over(x) }
  def default(o: Option[Double]) = o.getOrElse(0)
}
