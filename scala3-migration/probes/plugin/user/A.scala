package a
import opt._
@entityA class Foo(x: Int) {
  @nodeA def bar(i: Int): Int = i + x
  @nodeA def baz = List(x, Other.n)
}
object Other { def n = 7 }
