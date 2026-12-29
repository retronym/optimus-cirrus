package optimus.dalroundtrip
import java.time.{Instant, LocalDate}
import optimus.platform._
import optimus.platform.dal._
import optimus.platform.relational._
import optimus.platform.storable._

@embeddable final case class Money(amount: Int, currency: String)
@embeddable final case class Quote(on: Desk, at: Money)
@embeddable sealed trait Status
object Status { @embeddable case object Open extends Status; @embeddable final case class Closed(by: String) extends Status }
@stored @entity class Desk(@key val name: String, @indexed val size: Int) { @node def deals: List[Int] = DAL.backReference[Deal](_.desk).map(_.id).toList.sorted }
@stored @entity trait Named { val name: String; val kind: String = "deal"; val backup: Option[Desk] = None }
@stored @entity class Deal(
    @key val id: Int, val name: String, @indexed val desk: Desk, val more: Seq[Desk], val maybe: Option[Desk], val money: Money,
    val pair: (Desk, Int), val status: Status, val quote: Quote, @node val main: Desk, @node val units: Int, @indexed val tags: Set[String]) extends Named {
  val total: Int = units * 2
  private val hidden: Int = units + 1
  def shown = hidden
  @node def sizes: Int = desk.size + main.size + more.apar.map(_.size).sum + units
  @node(tweak = true) def rate: Int = 3
  @node def scaled: Int = sizes * rate
  @node(tweak = true) def cost: Money = Money(units, "AUD")
  @node def costs: String = cost.amount.toString + cost.currency
  @indexed def byMoney = money.currency
}
@embeddable final case class Wrapped(money: LazyEmbeddableWrapper[Money], day: java.time.DayOfWeek, by: Desk, more: Option[(Quote, Pet)])
@stored @entity class Pet(@key val name: String, val legs: Int)
@stored @entity class Owner(@key val name: String, @stored(childToParent = true) val pets: Set[Pet], @stored(childToParent = true) @node val lent: CovariantSet[Pet], @stored(childToParent = true) @node(tweak = true) val lost: Set[Pet]) {
  @node def legs: Int = pets.apar.map(_.legs).sum
}
@event class Booked(@key val ticket: String, val by: Desk, val on: LocalDate) { val label: String = ticket + "!" }

object Day extends Enumeration { type Day = Value; val Mon, Tue = Value }

object Main {
  def show(n: String)(v: => Any): Unit = println(s"### $n = ${try v catch { case t: Throwable => "THROWS " + t + (if (System.getenv("TRACE") != null) t.getStackTrace.take(25).mkString("\n  ", "\n  ", "") else "") }}")
  def plain(v: Any): Any = v match {
    case p: optimus.platform.pickling.PickledProperties => plain(p.asMap)
    case _: EntityReference => "<ref>"
    case m: Map[_, _] => m.toList.map { case (k, x) => k.toString -> plain(x) }.sortBy(_._1).mkString("{", ", ", "}")
    case s: Set[_] => s.toList.map(plain(_).toString).sorted.mkString("Set(", ", ", ")")
    case s: Iterable[_] => s.map(plain).mkString("[", ", ", "]")
    case o => o
  }
  def state(e: Entity): List[String] = e.getClass.getDeclaredFields.toList.filter(_.getName.endsWith("$impl")).filter(f => java.lang.reflect.Modifier.isVolatile(f.getModifiers))
    .map { f => f.setAccessible(true); f.getName + ":" + f.get(e).getClass.getSimpleName }.sorted

  /** The shapes that are registered for versioning. A custom-pickled field has no known type. */
  def shapes(): Unit = for (c <- Seq[Class[_]](classOf[Deal], classOf[Owner], classOf[Booked], classOf[Quote], classOf[Wrapped])) {
    val s = optimus.platform.versioning.runtime.TypeInfoRuntime.shapeOf(c, matchEmbeddable = true)
    show("shape of " + s.className)((s.isCanonical, s.fields.toList.mkString(", ")))
  }

  /** The DAL schema of each class, which the plugin's annotations mark the fields of. */
  def schema(): Unit = for (c <- List("Deal", "Named", "Owner", "Booked", "Quote")) {
    val i = optimus.platform.util.dalschema.ClassInfo.fromName("optimus.dalroundtrip." + c)
    show("schema of " + c)(i.fields().toList.map { f =>
      f.name + List("key" -> f.isKey, "indexed" -> f.isIndexed, "unique" -> f.isIndexedUnique, "private" -> !f.isPublic).collect { case (n, true) => " " + n }.mkString + ": " + f.association().getClass.getSimpleName + " " +
        f.returnType.fullName + f.annotations.map(_.shortName).filter(Set("key", "indexed", "node", "stored", "valAccessor")).sorted.distinct.mkString(" (", ",", ")")
    }.sorted.distinct.mkString("; "))
  }

  @entersGraph def write(): Unit = {
    val a = Desk("a", 1); val b = Desk("b", 2); val c = Desk("c", 4)
    val deal = Deal(7, "seven", a, Seq(b, c), Some(b), Money(5, "AUD"), (c, 9), Status.Closed("me"), Quote(b, Money(6, "NZD")), c, 100, Set("x", "y"))
    show("not stored")((deal.sizes, deal.total, deal.shown, deal.kind, deal.backup, deal.dal$isTemporary))
    show("equal")(deal == Deal(7, "seven", a, Seq(b, c), Some(b), Money(5, "AUD"), (c, 9), Status.Closed("me"), Quote(b, Money(6, "NZD")), c, 100, Set("x", "y")))
    newEvent(Booked.uniqueInstance("t1", a, LocalDate.of(2026, 1, 2), Instant.parse("2025-12-31T00:00:00Z"))) { DAL.put(a); DAL.put(b); DAL.put(c); DAL.put(deal) }
  }
  /** Refers to entities that are already stored. */
  @entersGraph def writeMore(): Unit = `given`(validTime := Instant.parse("2026-06-01T00:00:00Z"), transactionTime := Instant.parse("2026-06-01T00:00:00Z")) {
    val a = Desk.get("a"); val b = Desk.get("b")
    newEvent(Booked.uniqueInstance("t2", b, LocalDate.of(2026, 1, 3), Instant.parse("2025-12-31T00:00:00Z"))) { DAL.put(Deal(8, "eight", b, Nil, None, Money(1, "AUD"), (a, 1), Status.Open, Quote(a, Money(1, "EUR")), a, 1, Set("y"))) }
    val rex = Pet("rex", 4); val tweety = Pet("tweety", 2); val nemo = Pet("nemo", 0)
    newEvent(Booked.uniqueInstance("t5", a, LocalDate.of(2026, 1, 5), Instant.parse("2025-12-31T00:00:00Z"))) {
      List(rex, tweety, nemo).foreach(DAL.put(_)); DAL.put(Owner("ann", Set(rex, tweety), CovariantSet(nemo), Set.empty)); DAL.put(Owner("bob", Set(nemo), CovariantSet.empty, Set(rex))) }
  }
  @entersGraph def read(dsi: MemoryDsi): Unit = `given`(validTime := Instant.parse("2026-06-01T00:00:00Z"), transactionTime := Instant.parse("2026-06-01T00:00:00Z")) {
    def log(n: String)(v: => Any): Unit = { dsi.log.clear(); show(n)(v); println(s"### $n: queries = ${dsi.log.toList.map(_.replaceAll("\\(desk,[^)]*\\)", "(desk,<ref>)"))}") }
    val d = Deal.get(7)
    log("fields before use")(state(d))
    log("values")((d.id, d.name, d.money, d.status, d.units, d.total, d.shown, d.kind, d.tags.toList.sorted))
    log("desk")((d.desk.name, d.desk.dal$isTemporary))
    log("more")(d.more.map(_.name))
    log("maybe")(d.maybe.map(_.size))
    log("pair")((d.pair._1.name, d.pair._2))
    log("quote")((d.quote.on.name, d.quote.at))
    log("node val")(d.main.name)
    log("trait val")(d.backup)
    log("fields after use")(state(d))
    log("nodes")((d.sizes, d.scaled, `given`(d.rate := 10) { d.scaled }))
    log("same instance")(d.desk eq Desk.get("a"))
    log("equal")((Deal.get(7) == d, d.hashCode == Deal.get(7).hashCode, d == Deal.get(8)))
    log("option")((Deal.getOption(99), Deal.getOption(8).map(_.name)))
    log("missing")(Deal.get(99))
    log("index")(Desk.size.find(2).map(_.name))
    log("collection index")(Deal.tags.find("y").map(_.id).toList.sorted)
    log("def index")(Deal.byMoney.find("AUD").map(_.id).toList.sorted)
    log("event")({ val e = Booked.get("t1"); (e.ticket, e.on, e.label, e.validTime, e.by.name) })
    // Macros
    log("copy")({ val e = d.copyUnique(id = 70, name = "copy", desk = d.more.head); (e.id, e.name, e.desk.name, e.total, e.main eq d.main, e.sizes, e.dal$isTemporary, d.name) })
    log("copy event")({ val e = Booked.get("t1").copyUnique(ticket = "t3"); (e.ticket, e.label, e.on, e.validTime) })
    log("by name")({ val f = TweakableNodeFunction.byName(d.rate); (f(), `given`(f.tweakTo(5)) { (f(), d.scaled) }) })
    log("by field")({ val f = TweakableNodeFunction(d.cost).ofField(_.amount); (f(), `given`(f.tweakTo(9)) { (f(), d.costs) }) })
    log("back reference")(d.desk.deals)
    log("linked, from the parent")({ val o = Owner.get("ann"); (o.pets.map(_.name).toList.sorted, o.lent.map(_.name).toList, o.lost, o.legs) })
    log("linked, from the child")({ val nemo = Pet.get("nemo"); (Owner.pets.find(nemo).map(_.name), Owner.lent.find(nemo).map(_.name), Owner.lost.find(Pet.get("rex")).map(_.name)) })
    log("link infos")((Owner.info.properties.map(p => (p.name, p.getClass.getSimpleName, p.isChildToParent)).toList, Owner.info.linkages))
    log("query by index")(from(Desk).filter(_.size == 2).map(_.name).execute.toList)
    log("query")(from(Desk).permitTableScan.filter(_.size >= 2).map(_.name).execute.toList.sorted)
  }
  @entersGraph def modify(): Unit = `given`(validTime := Instant.parse("2026-06-01T00:00:00Z"), transactionTime := Instant.parse("2026-06-01T00:00:00Z")) {
    val d = Deal.get(8)
    newEvent(Booked.uniqueInstance("t4", d.desk, LocalDate.of(2026, 1, 4), Instant.parse("2025-12-31T00:00:00Z"))) { DAL.modify(d)(name = "changed", tags = Set("z")) }
  }
  def main(args: Array[String]): Unit = {
    val dsi = new MemoryDsi
    val resolver = DALEntityResolver.uniqueInstance(dsi)
    EvaluationContext.initialize(UntweakedScenarioState(new RuntimeEnvironment(null, resolver)))
    shapes(); schema()
    show("enumeration by its alias")({
      import optimus.platform.pickling._
      val out = new PropertyMapOutputStream; out.write(Day.Tue, Registry.picklerOf[Day.Day])
      val day = Registry.unpicklerOf[Day.Day].unpickle(out.value, new PickledMapWrapper(PickledProperties(Map.empty[String, Any]))); (day, day == Day.Tue)
    })
    show("write")(write())
    show("write more")(writeMore())
    dsi.entities.values.toList.sortBy(e => e.className + e.keys.map(k => plain(k.properties.toMap)).toString).foreach(e => show("entity")((e.className, plain(e.serialized.properties), e.keys.map(k => (k.typeName, plain(k.properties.toMap), k.unique, k.indexed)).sortBy(_.toString), e.types, e.serialized.linkages.map(_.toList.map { case (p, l) => (p, l.size) }.sortBy(_.toString)))))
    dsi.events.values.foreach(e => show("event")((e.className, plain(e.properties), e.keys.map(k => (k.typeName, plain(k.properties.toMap), k.unique, k.indexed)))))
    show("read")(read(dsi))
    show("modify")(modify())
    show("modified")(dsi.entities.values.toList.filter(_.className.endsWith("Deal")).map(e => (plain(e.serialized.properties.get("name")), plain(e.serialized.properties.get("total")), e.keys.map(k => plain(k.properties.toMap)).map(_.toString).sorted)).sortBy(_.toString))
    System.exit(0)
  }
}
