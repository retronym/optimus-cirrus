package user
import optimus.platform._
import optimusapi._

trait Desk { def name: String; def city: Option[String] }
trait Trade {
  def id: Int; def qty: Int; def price: Double; def name: String; def note: Option[String]; def desk: Desk
  def tags: Set[String]
  def scaled(by: Int): Int
  def between(lo: Int)(hi: Int): Boolean
  def bump(by: Int = 3): Int
  def pick(x: => Int): Int
}
final case class DeskI(name: String, city: Option[String]) extends Desk
final case class T(id: Int, qty: Int, price: Double, name: String, note: Option[String], desk: Desk, tags: Set[String]) extends Trade {
  def scaled(by: Int) = qty * by; def between(lo: Int)(hi: Int) = lo <= qty && qty <= hi; def bump(by: Int) = qty + by; def pick(x: => Int) = x
}
final case class Out(name: String, total: Double)
object Ext { implicit class TradeOps(t: Trade) { def big(limit: Int): Boolean = t.qty > limit; def notional: Double = t.qty * t.price } }
import Ext._

object Queries {
  val d1 = DeskI("fx", Some("London")); val d2 = DeskI("rates", None)
  val trades: Query[Trade] = from(Seq[Trade](T(1, 10, 1.5, "abc", Some("x"), d1, Set("a")), T(2, 20, 2.5, "bcd", None, d2, Set("b")), T(3, 5, 9.0, "cde", Some("yy"), d1, Set())))
  val desks: Query[Desk] = from(Seq[Desk](d1, d2))
  def isBig(t: Trade): Boolean = t.qty > 7
  val field = 10
  val pred: Trade => Boolean = _.qty > 7

  def all(local: Int, names: Set[String]): Seq[(String, Query[_])] = {
    val limit = local * 2
    val out = Seq.newBuilder[(String, Query[_])]
    def add(n: String, q: Query[_]): Unit = { out += ((n, q)) }

    ;{ val q = trades.filter(t => t.id == 1); add("eq", q) }
    { val q = trades.filter(_.qty >= 10); add("compare", q) }
    { val q = trades.filter(t => t.price == t.qty); add("eqMixedNumeric", q) }
    { val q = trades.filter(t => t.qty > 7 && (t.name == "abc" || t.price < 3.0)); add("andOr", q) }
    { val q = trades.filter(t => !t.name.isEmpty && !(t.id == 2)); add("not", q) }
    { val q = trades.map(t => t.desk.name); add("nested property", q) }
    { val q = trades.map(t => t.scaled(3)); add("method args", q) }
    { val q = trades.filter(t => t.between(1)(12)); add("curried args", q) }
    { val q = trades.map(t => t.bump()); add("default arg", q) }
    { val q = trades.map(t => Out(total = t.price, name = t.name)); add("named args", q) }
    { val q = trades.map(t => t.pick(t.qty + 1)); add("by-name arg", q) }
    { val q = trades.filter(t => t.qty < limit && t.id != local); add("captured local", q) }
    { val q = trades.filter(t => t.qty == field); add("captured field", q) }
    { val q = trades.filter(t => t.qty == limit * 2 + 1); add("constant fold side", q) }
    { val q = trades.filter(t => names.contains(t.name)); add("contains set", q) }
    { val q = trades.filter(t => List("abc", "cde").contains(t.name)); add("contains literal list", q) }
    { val q = trades.map(t => (t.name, t.qty)); add("tuple result", q) }
    { val q = trades.map(t => t.name -> t.qty); add("arrow tuple", q) }
    { val q = trades.map(t => (t.name, t.qty)).map { case (n, q) => n + q }; add("pattern lambda", q) }
    { val q = trades.map(t => Out(t.name, t.price * t.qty)); add("case class new", q) }
    { val q = trades.map(t => new Out(t.name, 1.0)); add("explicit new", q) }
    { val q = trades.filter(t => t.big(8)); add("implicit class", q) }
    { val q = trades.map(t => t.notional); add("implicit class prop", q) }
    { val q = trades.filter(t => t.name.contains("b")); add("string contains", q) }
    { val q = trades.filter(t => t.name.startsWith("a")); add("string startsWith", q) }
    { val q = trades.map(t => t.name.length); add("string length", q) }
    { val q = trades.map(t => t.name.take(2)); add("string ops", q) }
    { val q = trades.map(t => s"${t.name}-${t.id}"); add("interpolator", q) }
    { val q = trades.filter(t => t.note.isDefined); add("option isDefined", q) }
    { val q = trades.filter(t => t.note.contains("x")); add("option contains", q) }
    { val q = trades.map(t => t.note.map(n => n.length).getOrElse(0)); add("option map getOrElse", q) }
    { val q = trades.filter(t => t.desk.city.exists(c => c == "London")); add("option exists", q) }
    { val q = trades.filter(t => t.note == Some("x")); add("option == Some", q) }
    { val q = trades.filter(t => t.note == None); add("option == None", q) }
    { val q = trades.map(t => t.tags.mkString(",")); add("set mkString overload", q) }
    { val q = trades.map(t => t.qty.toDouble); add("toDouble", q) }
    { val q = trades.map(t => (t.qty: Double)); add("numeric widening", q) }
    { val q = trades.map(t => if (t.qty > 7) "big" else t.name); add("if", q) }
    { val q = trades.map(t => if (t.qty > 7) Some(t.name) else None); add("if option lub", q) }
    { val q = trades.filter(t => t.desk.isInstanceOf[DeskI]); add("isInstanceOf", q) }
    { val q = trades.map(t => t.desk.asInstanceOf[DeskI].name); add("asInstanceOf", q) }
    { val q = trades.map(t => (t.name: String)); add("typed", q) }
    { val q = trades.filter(isBig); add("eta method", q) }
    { val q = trades.filter(pred); add("function value", q) }
    { val q = trades.map { t => val x = t.qty; x + 1 }; add("block with val", q) }
    { val q = trades.filter(t => t.name != null); add("null compare", q) }
    { val q = trades.flatMap(t => desks.filter(d => d.name == t.desk.name)); add("nested query", q) }
    { val q = trades.flatMap(t => desks.filter(d => d.name == t.desk.name).map(d => (t.id, d.name))); add("nested query map", q) }
    { val q = trades.groupBy(t => t.desk.name).map(g => (g._1, g._2.average(x => x.qty))); add("nested aggregate", q) }
    { val q = trades.groupBy[Trade]; add("group overload", q) }
    { val q = (for (t <- trades if t.qty > 7) yield t.name); add("for filter", q) }
    { val q = (for (t <- trades; d <- desks if d.name == t.desk.name) yield (t.id, d.name)); add("for two gens", q) }
    { val q = (for ((k, g) <- trades.groupBy(t => t.desk.name)) yield k); add("for tuple pattern", q) }
    { val q = (for (t <- trades; n = t.qty * 2) yield n + 1); add("for val", q) }
    { val q = (for (t <- trades; n = t.qty * 2 if n > 15) yield (t.id, n)); add("for val if", q) }
    { val q = trades.innerJoin(desks).on((t, d) => t.desk.name == d.name); add("join on", q) }
    { val q = trades.innerJoin(desks).on(Seq("name")); add("join on fields overload", q) }
    { val q = (for ((t, d) <- trades.innerJoin(desks).on((t, d) => t.desk.name == d.name)) yield Out(d.name, t.price)); add("join yield", q) }
    { val q = trades.permitTableScan.filter(t => t.id == 1); add("permitTableScan", q) }
    out.result()
  }
  def main(a: Array[String]): Unit = {
    for ((n, q) <- all(4, Set("abc"))) { println(s"### $n"); println(q.explain); println("  => " + q.execute.map(x => x match { case (k, v: Query[_]) => k; case x => x }).mkString("; ")) }
    println("### overload average(f)"); println(trades.average(t => t.qty)); println(QueryState.lastAggregate.get().fold(_.toString, l => new optimus.platform.relational.tree.Printer().apply(l)))
    println("### overload average"); println(trades.map(t => t.qty).average)
  }
}
