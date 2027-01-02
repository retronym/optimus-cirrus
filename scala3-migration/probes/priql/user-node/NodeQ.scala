package user
import optimus.platform._

/** Each case is a method, so that javap shows which variant of Lambda1.create it calls. */
object NodeQ {
  import Model._
  def plain = rows.map(t => t.qty)
  def nodeProperty = rows.map(t => t.value)
  def nodeCall = rows.filter(t => Calc.risk(t.qty) > 3)
  def asyncCall = rows.map(t => Calc.slow(t.qty) + 1)
  def nodeInTuple = rows.map(t => (t.qty, t.value))
  def nodeInConstant = rows.filter(t => t.qty == Calc.risk(3))
  def nodeOutside = { val r = Calc.risk(3); rows.filter(t => t.qty == r) }
  def nodeInInnerQuery = rows.flatMap(t => rows.filter(u => Calc.risk(u.qty) == t.qty))
  def nodeInOuterQuery = rows.filter(t => t.value > 3).map(t => t.qty)
  def etaNode = rows.filter(t => Calc.big(t))
  def joinOn = rows.innerJoin(rows).on((a, b) => a.value == b.qty)
  def notReified = rows.map { t => val v = t.value; v + 1 }
  def nodeInListClosure = rows.map(t => List(1, 2).map(i => Calc.risk(i + t.qty)).sum)
  def nodeInOptionClosure = rows.map(t => Option(t.qty).map(q => Calc.risk(q)).isDefined)
}
