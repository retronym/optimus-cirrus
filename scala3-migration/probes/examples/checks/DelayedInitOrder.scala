/** What an object or class that extends DelayedInit runs, and when. */
package di
trait Holder extends DelayedInit { val code = scala.collection.mutable.ListBuffer[() => Unit](); def delayedInit(b: => Unit): Unit = { code += (() => b) }; def main(a: Array[String]): Unit = { println("main, " + a.length + " args"); code.foreach(_()) } }
abstract class Base(val m: String)(implicit o: Ordering[Int]) extends Holder { def mm = m + o.compare(1, 2) }
trait Mix { val mx = { println("Mix init"); 5 }; def intercept(s: Any) = println("> " + s) }
trait Mix2 extends Mix { val my = mx + 1; println("Mix2 init") }
object A extends Base("m") with Mix2 {
  println("body " + mm + mx + my)
  val x = { println("x"); 41 }
  private var y = 1
  val onlyLocal = 9; println(onlyLocal)
  private val elided = 10; println(elided)
  lazy val z = { println("z"); x + 1 }
  def f(i: Int) = { y += i; y + x }
  println(List(1, 2).map(_ + f(1)))
  object Inner { val q = x }
  class C { def g = x + y + Inner.q }
  println(new C().g + z)
  val (p1, p2) = (1, "two"); println(p1 + p2)
}
class B(n: Int) extends Base("b") { val s = n + 1; println("B " + s); def t = n * s }
object Main { def main(a: Array[String]): Unit = { println("start"); A.main(Array("1")); println((A.x, A.z)); val b = new B(3); println(("before", b.s)); b.main(a); println((b.s, b.t)) } }
