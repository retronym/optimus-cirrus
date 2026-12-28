package user
import optimus.platform._
import optimusapi._
import Queries.trades
object RowQ {
  def main(a: Array[String]): Unit = {
    val q = for (t <- trades) yield new Row { val label = t.name; val total = t.price * t.qty; val twice = total * 2 }
    val r = q.filter(p => p.total > 20.0).map(p => p.label)
    println(r.explain); println("  => " + r.execute.mkString("; "))
    println(q.execute.map(x => x.total))
  }
}
