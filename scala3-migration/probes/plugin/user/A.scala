package a
import opt._
import opt.Api._

@entityA class Foo(x: Int) {
  @nodeA def bar(i: Int): Int = i + x
  @nodeA def baz = List(x, Other.n)
  @nodeA def two(i: Int, s: String) = s * i
  @nodeA def curried(i: Int)(j: Int) = i * j
  @nodeA def noParens(): Int = x
  @nodeA def byName(i: => Int): Int = i + i
  @nodeA def varargs(is: Int*): Int = is.sum
  @nodeA def dflt(i: Int = x, j: Int = 100): Int = i + j
  class Inner(val n: Int)
  @nodeA def inner(i: Inner): Inner = new Inner(i.n + x)
  def viaThis: Node[Int] = asNode(bar(2))
}
object Other { def n = 7 }

// The agent has nothing to wait for where a node returns no value, so @loom must not list these calls.
@entityA class NoValue(x: Int) {
  @nodeA def check(i: Int): Unit = if (i > x) sys.error("too big")
  @nodeA def twice(i: Int): Int = { check(i); check(i + 1); i * 2 }
}

@entityA class Over {
  @nodeA def f(i: Int): String = "int" + i
  @nodeA def f(s: String): String = "str" + s
  @nodeA def f(xs: List[Int]): String = "ints" + xs
  @nodeA @scala.annotation.targetName("fStrs") def f(xs: List[String]): String = "strs" + xs
}

@entityA class Gen[A, B <: AnyRef](val a: A, val b: B) {
  @nodeA def pair: (A, B) = (a, b)
  @nodeA def poly[T](t: T, u: A): (T, A) = (t, u)
  @nodeA def ctx[T](t: List[T])(implicit o: Ordering[T]): T = t.max
}

@entityA abstract class Base(val k: Int) {
  @nodeA def abs(i: Int): Any
  @nodeA def conc(i: Int): Int = i + k
  @nodeA val v: Int = k * 2
  @nodeA def toVal: Int = 1
  @nodeA protected def prot(i: Int): Int = i * 3
  @nodeA private def priv(i: Int): Int = i * 5
  @nodeA private[a] def pkg(i: Int): Int = i * 7
  def usePriv: Node[Int] = asNode(priv(1))
  def closPriv: List[Node[Int]] = List(1, 2).map(i => asNode(priv(i)))
  object In { def p(b: Base): Node[Int] = asNode(b.priv(9)) }
}
object Base { val hand = "written"; def peek(b: Base) = asNode(b.priv(10)) }

trait Mix {
  @nodeA def conc(i: Int): Int
  @nodeA def stacked(i: Int): String = "Mix" + i
}
trait MixTop extends Mix {
  @nodeA override def stacked(i: Int): String = "Top(" + super.stacked(i) + ")"
  def superNode(i: Int): Node[String] = asNode(super.stacked(i))
}

object Outer {
  @entityA class Nested(val s: String) { @nodeA def len: Int = s.length }
  class Deep { @entityA class Leaf { @nodeA def one = 1 } }
}
@entityA class Args(val i: Int, val s: String = "dflt") { @nodeA def show = s + i }
@entityA class Tys[T](val ts: T*)(implicit val ord: Ordering[T]) { @nodeA def mx = ts.max }
@entityA case class Case(i: Int) { @nodeA def twice = i * 2 }

trait Refl { type T; @nodeA def make: T }

object Inl {
  @inline final def plain(f: Foo) = asNode(f.bar(5))
}
@entityA abstract class Members {
  type M <: AnyRef
  class Own
  @nodeA def byMember[T <: M](t: T): Int = 1
  @nodeA def byClass[T <: Own](t: T, n: Int): Int = n
  @nodeA def byLists(m: M)(o: List[Own]): Int = 3
}
