package user
import optimus.platform._
import optimus.platform.relational.aggregation._
import optimus.platform.relational.tree.TypeInfo
import optimus.platform.relational._

trait HasName { def name: String }
trait Priced { def price: Double }
trait Sized { def qty: Int }
trait Row extends Priced with Sized
trait Place { def place: String }
trait Totals { def total: Double; def largest: Int }
trait Sale extends Place with Row
final case class SaleI(place: String, price: Double, qty: Int) extends Sale
trait Label { def label: String; def city: Option[String] }
trait PlaceLabel extends Place with Label
final case class PL(place: String, label: String, city: Option[String]) extends PlaceLabel
trait Tagged { def tag: String }

/** Operators that probes/priql's cut-down Query does not have. */
object More {
  import Queries.{trades, desks}
  val none: Trade = T(0, 0, 0, "none", None, Queries.d1, Set())
  val labels: Query[PlaceLabel] = from(Seq[PlaceLabel](PL("a", "x", Some("p")), PL("a", "x", None), PL("b", "y", None), PL("c", "x", None), PL("c", "z", None)))
  val sales: Query[Sale] = from(Seq[Sale](SaleI("a", 1.5, 2), SaleI("b", 2.5, 3), SaleI("a", 4.0, 5)))

  def queries: Seq[(String, () => Query[_])] = Seq(
    "sortBy" -> (() => trades.sortBy(t => t.name)),
    "sortBy tuple" -> (() => trades.sortBy(t => (t.qty > 7, t.id))),
    "union" -> (() => trades.filter(_.id == 1).union(trades.filter(_.id == 2))),
    "distinct" -> (() => trades.map(t => t.desk.name).distinct),
    "mapValues" -> (() => trades.groupBy(t => t.desk.name).mapValues(g => g.map(_.qty).sum).map(t => t)),
    "anonymous rows are equal by value" -> (() => trades.map(t => new HasName { def name = t.desk.name }).distinct.map(_.name)),
    "leftOuterJoin" -> (() => trades.leftOuterJoin(desks).on((t, d) => t.desk.name == d.name).map(p => p._1.id)),
    "join, two keys" -> (() => trades.innerJoin(trades).on((a, b) => a.id == b.id && a.qty == b.qty).map(p => (p._1.id, p._2.id))),
    "join, one-sided condition" -> (() => trades.innerJoin(desks).on((t, d) => t.desk.name == d.name && t.qty > 7).map(p => p._1.id)),
    "join, no hash key" -> (() => trades.innerJoin(desks).on((t, d) => t.name.length > d.name.length).map(p => (p._1.id, p._2.name))),
    "withRightDefault" -> (() => desks.leftOuterJoin(trades).on((d, t) => d.name == t.name).withRightDefault(d => none).map(p => (p._1.name, p._2.id))),
    "extendTyped" -> (() => sales.extendTyped(t => new Tagged { def tag = t.place + "!" }).map(t => (t.tag, t.qty))),
    "extendTypedValue" -> (() => sales.extendTypedValue(new Tagged { def tag = "v" }).map(t => (t.tag, t.qty))),
    "replace" -> (() => sales.replace(t => new Priced { def price = t.price * 2 }).map(t => (t.qty, t.price))),
    "replaceValue" -> (() => sales.replaceValue(new Priced { def price = 0.5 }).map(t => (t.qty, t.price))),
    "aggregateBy" -> (() => sales.aggregateBy[Place, Row, Totals](q => new Totals { def total = q.sum(_.price); def largest = q.max(_.qty) }).map(t => (t.place, t.total, t.largest))),
    "aggregateBy, default rules" -> (() => sales.aggregateByImplicit[Place, Row, Row].map(t => (t.place, t.price, t.qty))),
    "aggregateBy, default string rule" -> (() => labels.aggregateByImplicit[Place, Label, Label].map(t => (t.place, t.label, t.city))),
    "aggregateBy, implicit rule" -> (() => { implicit val rule: NodeFunction1[Query[Row], Row] = customAggregate((q: Query[Row]) => new { def price = q.max(_.price) }); sales.aggregateByImplicit[Place, Row, Row].map(t => (t.place, t.price, t.qty)) }),
    "untype" -> (() => trades.map(t => t.id).untype.map(d => d.toString.length > 0)),
    "redundant map" -> (() => trades.map(t => t))
  )
  def values: Seq[(String, () => Any)] = Seq(
    "sum" -> (() => trades.sum(t => t.qty)),
    "average" -> (() => trades.average(t => t.price)),
    "average, no lambda" -> (() => trades.map(t => t.qty).average),
    "variance" -> (() => trades.variance(t => t.price)),
    "stddev" -> (() => trades.stddev(t => t.price)),
    "corr" -> (() => trades.corr(t => t.price, t => t.qty.toDouble)),
    "min" -> (() => trades.min(t => t.qty)),
    "max" -> (() => trades.max(t => t.price)),
    "count" -> (() => trades.count(t => t.qty > 7)),
    "foldLeft" -> (() => trades.foldLeft(0)((a, t) => a + t.qty)),
    "reduce" -> (() => trades.map(t => t.qty).reduce((a, b) => a * b)),
    "headOption" -> (() => trades.filter(t => t.id == 3).headOption.map(_.name))
  )
}
