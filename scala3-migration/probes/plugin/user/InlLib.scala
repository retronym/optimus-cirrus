package inl
import opt._
import opt.Api._
@entityA class I(val x: Int) {
  @nodeA def pub(i: Int): Int = i + x
  @nodeA private def hidden(i: Int): Int = i * 100
  inline def viaPub(i: Int): Node[Int] = asNode(this.pub(i))
  inline def viaPrivate(i: Int): Node[Int] = asNode(this.hidden(i))
  inline def liftedPub(i: Int): Int = lift(this.pub(i))
}
