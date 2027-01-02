package user
import optimus.platform._
import optimusapi._
@entity object Calc {
  @node def risk(q: Int): Int = q * 2
  @async def slow(q: Int): Int = q + 1
  @node def big(p: Pos): Boolean = p.qty > 1
}
@entity class Pos(val qty: Int) { @node def value: Int = qty * 3; override def toString = s"Pos($qty)" }
object Model { val rows: Query[Pos] = from(List(new Pos(1), new Pos(2), new Pos(6))) }
object NodeMain {
  import NodeQ._
  def main(a: Array[String]): Unit = for ((n, q) <- List[(String, Query[_])](
    "plain" -> plain, "nodeProperty" -> nodeProperty, "nodeCall" -> nodeCall, "asyncCall" -> asyncCall, "nodeInTuple" -> nodeInTuple,
    "nodeInConstant" -> nodeInConstant, "nodeOutside" -> nodeOutside, "nodeInInnerQuery" -> nodeInInnerQuery, "nodeInOuterQuery" -> nodeInOuterQuery,
    "etaNode" -> etaNode, "joinOn" -> joinOn, "notReified" -> notReified, "nodeInListClosure" -> nodeInListClosure, "nodeInOptionClosure" -> nodeInOptionClosure))
    { println(s"### $n"); println(q.explain); println("  => " + q.execute.mkString("; ")) }
}
