package user
import java.io.ByteArrayOutputStream
import optimus.platform._
import optimus.platform.relational._
import optimus.platform.relational.pivot._

trait HasBook { def book: String }
trait HasAreaYear { def area: String; def year: Int }
trait HasAll extends HasAreaYear with HasBook { def qty: Int }
trait Pos { def area: String; def book: String; val year: Int; def qty: Int; def amount: Double; def note: Option[String]; def scaled(by: Int): Int }
class PosI(val area: String, val book: String, val year: Int, val qty: Int, val amount: Double, val note: Option[String]) extends Pos { def scaled(by: Int) = qty * by }
/** Redeclares what it inherits: pivots only see the fields that the element type declares itself. */
trait Pos2 extends HasAll { def book: String; def area: String; def year: Int; def qty: Int }
class Pos2I(val area: String, val book: String, val year: Int, val qty: Int) extends Pos2
final case class Stat(min: Int, max: Int)

/** A pivot made in a class, and used through the inferred types of its members. */
class Report(ps: Query[Pos], factor: Int) {
  val byYear = ps.pivotOn(t => t.year)
  def table = byYear.groupOn(t => (t.area, t.book)).addDataField("scaled", q => q.map(t => t.qty * factor).sum)
}

object Pivots {
  val ps: Query[Pos] = from(Seq[Pos](
    new PosI("fx", "b1", 2020, 1, 1.5, None), new PosI("fx", "b1", 2021, 2, 2.5, Some("x")), new PosI("fx", "b2", 2020, 4, 3.5, None),
    new PosI("eq", "b1", 2020, 8, 4.5, Some("y")), new PosI("eq", "b3", 2021, 16, 5.5, None), new PosI("eq", "b3", 2021, 32, 6.5, Some("y"))))
  val typed: Query[Pos2] = from(Seq[Pos2](new Pos2I("fx", "b1", 2020, 1), new Pos2I("eq", "b2", 2021, 2), new Pos2I("fx", "b2", 2021, 4)))

  private def show(v: Any): String = v match {
    case d: DynamicObject => d.getAll.map { case (k, v) => s"$k=${show(v)}" }.mkString("{", ", ", "}")
    case v => Main.value(v)
  }
  /** The table's fields, the methods of its row class, and its rows. */
  @async def all[L, R <: DynamicObject, T](p: PivotTable[L, R, T]): String =
    s"pivot ${p.pivotFields.map(_.name)}, row ${p.rowFields.map(_.name)}, data ${p.dataFields.map(_.name)}, class ${p.rowClass.getName.replaceAll("\\$\\d+$", "")} ${p.rowClass.getDeclaredMethods.map(_.getName).filterNot(_.contains("$")).distinct.sorted.toList}: " +
      Query.execute(p).map(show).mkString("; ")
  @async def text[L, R <: DynamicObject, T](p: PivotTable[L, R, T]): String = { val o = new ByteArrayOutputStream; Query.displayTo(p, o, None: Option[java.time.ZoneId]); o.toString }

  def queries: Seq[(String, () => Any)] = {
    val out = Seq.newBuilder[(String, () => Any)]
    def add(n: String, q: () => Any): Unit = out += ((n, q))
    add("pivotOn", () => all(ps.pivotOn(t => t.year).groupOn(t => t.area)))
    add("no row field", () => all(ps.pivotOn(t => t.year)))
    add("pivotOn placeholder", () => all(ps.pivotOn(_.year).groupOn(_.area).addDataField("n", _.count)))
    add("pivotOn two fields", () => all(ps.pivotOn(t => (t.year, t.book)).groupOn(t => t.area).addDataField("qty", q => q.map(_.qty).sum)))
    add("pivotOn after filter", () => all(ps.filter(t => t.qty > 2).pivotOn(t => t.area).groupOn(t => t.book).addDataField("qty", q => q.sum(_.qty))))
    add("pivotOn a nested property takes the last name", () => { val p = Queries.trades.pivotOn(t => t.desk.name); p.pivotFields.map(_.name) })
    add("pivotOn an operator takes the argument", () => { val p = ps.pivotOn(t => t.qty + t.year); p.pivotFields.map(_.name) })
    add("pivotOnTyped", () => all(typed.pivotOnTyped[HasBook].groupOn(t => t.area).addDataField("qty", q => q.sum(_.qty))))
    add("pivotOnTyped two fields", () => all(typed.pivotOnTyped[HasAreaYear].groupOn(t => t.book).addDataField("qty", q => q.sum(_.qty))))
    add("pivotOnTyped inherited fields", () => { val p = typed.pivotOnTyped[HasAll]; p.pivotFields.map(_.name) })
    add("addPivotField", () => all(ps.pivotOn(t => t.year).addPivotField(t => t.book).groupOn(t => t.area).addDataField("qty", q => q.sum(_.qty))))
    add("addPivotField keeps the row type", () => { val p = ps.pivotOn(t => t.year).addRowField(t => t.area).addPivotField(t => t.book); Query.execute(p).map(r => r.area) })
    add("addRowField", () => all(ps.pivotOn(t => t.year).addRowField(t => t.area).addDataField("qty", q => q.sum(_.qty))))
    add("addRowField twice", () => all(ps.pivotOn(t => t.year).addRowField(t => t.qty).addRowField(t => t.area)))
    add("row fields", () => { val p = ps.pivotOn(t => t.year).addRowField(t => t.area).addRowField(t => t.qty); Query.execute(p).map(r => (r.area.toUpperCase, r.qty + 1)) })
    add("row field, Option", () => { val p = ps.pivotOn(t => t.year).groupOn(t => t.note); Query.execute(p).map(r => r.note.getOrElse("-")) })
    add("row by name", () => { val p = ps.pivotOn(t => t.year).groupOn(t => t.area).addDataField("n", q => q.count); Query.execute(p).map(r => (r("area"), show(r.get("2021")), r.contains("2019"))) })
    add("groupOn two fields", () => all(ps.pivotOn(t => t.year).groupOn(t => (t.area, t.book)).addDataField("qty", q => q.sum(_.qty))))
    add("groupOnTyped", () => all(typed.pivotOn(t => t.book).groupOnTyped[HasAreaYear].addDataField("qty", q => q.sum(_.qty))))
    add("groupOnTyped row fields", () => { val p = typed.pivotOn(t => t.qty).groupOnTyped[HasBook].groupOnTyped[HasAreaYear]; Query.execute(p).map(r => (r.book, r.area, r.year)) })
    add("map", () => all(ps.pivotOn(t => t.year).groupOn(t => t.area).map(items => new { val total = items.map(_.qty).sum; val mean = items.map(_.amount).average })))
    add("map, infix block", () => all(ps.pivotOn(_.year).groupOn(_.area) map { items => new { val c = items.count } }))
    add("map ignores defs", () => all(ps.pivotOn(t => t.year).groupOn(t => t.area).map(items => new { val n = items.count; def twice = 2 })))
    add("map with nested lambdas", () => { val least = 2; all(ps.pivotOn(t => t.year).groupOn(t => t.area).map { items => new { val stat = { val qs = items.filter(t => t.qty >= least).map(t => t.scaled(2)).execute.toSeq; if (qs.isEmpty) None else Some(Stat(qs.min, qs.max)) } } }) })
    // Pivots with a pattern match inside are made in steps: the entity plugin rejects the owners in the 2.13 macros' output otherwise.
    add("map with groupBy", () => { val p = ps.pivotOn(t => t.year).groupOn(t => t.area); val q = p.map(items => new { val byBook = items.groupBy(t => t.book).map { case (a, g) => (a, g.map(_.qty).sum) } }); all(q) })
    add("map with a pattern", () => { val p = ps.pivotOn(t => t.year).groupOn(t => t.area); val q = p.map(items => new { val notes = items.execute.map(_.note match { case Some(n) => n; case None => "" }).toSeq }); all(q) })
    add("map after addDataField", () => all(ps.pivotOn(t => t.area).groupOn(t => t.book).addDataField("a", q => q.min(_.qty)).map(q => new { val b = q.max(_.qty) })))
    add("map keeps the row type", () => { val p = ps.pivotOn(t => t.year).groupOn(t => t.area).map(q => new { val n = q.count }); Query.execute(p).map(r => r.area) })
    add("addDataField, name from a variable", () => { val n = "x" + 1; all(ps.pivotOn(t => t.year).groupOn(t => t.area).addDataField(n, q => q.count)) })
    add("Raw fields", () => ps.pivotOn(t => t.year).addRowFieldRaw(new RowField("area")).addPivotFieldRaw(new PivotField("book")).rowFields.map(_.name))
    add("pivot of anonymous rows", () => { import scala.language.reflectiveCalls // Scala 3 needs this, and the row type spelled out
      all(ps.map[AnyRef { val where: String; val qty: Int; val year: Int }](t => new { val where = t.area + "/" + t.book; val qty = t.qty; val year = t.year }).pivotOn(t => t.year).groupOn(t => t.where).addDataField("qty", q => q.sum(_.qty))) })
    add("pivot in a class", () => all(new Report(ps, 10).table))
    add("row fields of a pivot in a class", () => Query.execute(new Report(ps, 10).table).map(r => r.area + r.book))
    add("display", () => text(ps.pivotOn(t => (t.year, t.book)).groupOn(t => t.area).map(items => new { val total = items.map(_.qty).sum; val mean = items.map(_.amount).average })))
    out.result()
  }
}
