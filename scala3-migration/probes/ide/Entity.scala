package ideprobe
import opt._
import opt.Api._

@entityA class Trade(val qty: Int, val name: String = "n") {
  @nodeA def scaled(i: Int): Int = qty * i
  @nodeA def inferred = List(qty)
  def refined = Rows.row(qty) // a transparent inline result
}
object Rows { transparent inline def row(i: Int): Any = new Row(i) }
class Row(val n: Int)
