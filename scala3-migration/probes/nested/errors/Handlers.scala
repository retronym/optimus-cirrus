package eerr
import optimus.platform._
@entity class Wrong {
  @node(tweak = true) def a: Int = 1
  def a_:=(i: String): Seq[Tweak] = Nil
  @node(tweak = true) def b: Int = 1
  def b_:=(i: Int): Int = 2
}
