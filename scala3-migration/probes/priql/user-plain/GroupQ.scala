package user
import optimus.platform._
import optimusapi._
import Queries.trades
object GroupQ { // same form as 05_GroupBy.scala:30-35
  def main(a: Array[String]): Unit = {
    val q = for ((key, group) <- trades.groupBy(t => t.desk.name)) yield new { val portfolio = key; val avg = group.average(p => p.qty) }
    println(q.explain)
    q.execute.foreach(p => println("  => " + p.portfolio + " " + p.avg))
  }
}
