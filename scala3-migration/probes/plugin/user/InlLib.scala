package inl
import opt._
import opt.Api._
@entityA class I(val x: Int) {
  @nodeA def pub(i: Int): Int = i + x
  @nodeA private def hidden(i: Int): Int = i * 100
  inline def viaPub(i: Int): Node[Int] = asNode(this.pub(i))
  @nodeA private def hidden(s: String): String = s + x
  @nodeA private def generic[T](t: T): List[T] = List(t, t)
  inline def viaOverload(s: String): Node[String] = asNode(this.hidden(s))
  inline def viaGeneric[T](t: T): Node[List[T]] = asNode(this.generic[T](t))
  inline def onAnother(o: I, i: Int): Node[Int] = asNode(o.hidden(i))
  inline def direct(i: Int): Int = this.hidden(i)
  inline def viaPrivate(i: Int): Node[Int] = asNode(this.hidden(i))
  inline def liftedPub(i: Int): Int = lift(this.pub(i))
}
