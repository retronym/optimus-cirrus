package enest
/** The platform package object normally exposes this API; platform itself is not built here. */
object Api extends optimus.core.CoreAPI
import optimus.platform._
import enest.Api._
import optimus.graph.{NodeTaskInfo, Settings}
import optimus.platform.storable.Entity

class Desk(val name: String) {
  @entity class Trade(val id: Int) {
    @node(tweak = true) def price: Int = id * 10
    @node def label: String = name + price
    @node def add(i: Int): Int = price + i
    @node def fresh: Object = new Object
    @node private def hidden: Int = 9
    @node def seen: Int = hidden + 1
    @node def met: Boolean = List(1, 2).apar.map(i => meet(i)).forall(identity)
    @node def meet(i: Int): Boolean = Meet.arrive()
  }
  object Trade { def two: Trade = Trade(2) }
  @entity class Alone(val id: Int) { @node def twice: Int = id * 2 }
  @entity class NoArgs { @node def hello: String = "hello " + name }
  @entity trait Shape { @node(tweak = true) def sides: Int = 0; @node def text: String = "sides " + sides }
  @entity class Square extends Shape { @node(tweak = true) override def sides: Int = 4 }
  @entity class Cube extends Square { @node(tweak = true) override def sides: Int = 6; @node def faces: Int = sides }
  @entity object Totals { @node(tweak = true) def rate: Int = 3; @node def all: String = name + rate }
  object Inside { @entity class Deep(val n: Int) { @node(tweak = true) def m: Int = n + 1; @node def owner: String = name + m } }
  class Level { val tag = name + "!"; @entity class Deeper { @node(tweak = true) def x: Int = 1; @node def y: String = tag + x } }
}
class Box[A](val a: A) {
  @entity class Item(val n: Int) { @node(tweak = true) def get: A = a; @node def both: (A, Int) = (get, n); @node def list(xs: List[A]): List[A] = a :: xs }
}
trait Mixed { def base: Int; @entity class Part(val n: Int) { @node def sum: Int = base + n } }
class MixedIn(val base: Int) extends Mixed
object MixedObject extends Mixed { val base = 100 }
@entity class Book(val title: String) {
  @node(tweak = true) def pages: Int = 10
  @entity class Page(val n: Int) { @node(tweak = true) def words: Int = n; @node def text: String = title + n + "/" + pages + " " + words }
}
@entity class Appendix(t: String) extends Book(t)
object Holder { class C(val k: Int) { @entity class InC { @node def kk: Int = k } } }
class Outside extends Desk("sub") { @entity class Special extends Square { @node(tweak = true) override def sides: Int = 44 } }

@entity class Rates(val start: Int) {
  @node(tweak = true) def rate: Int = start
  @node(tweak = true) def other: Int = 5
  @node(tweak = true) def total: Int = rate + other
  def total_:=(t: Int): Seq[Tweak] = Tweaks.byValue(rate := t - 1, other := 1)
  @node(tweak = true) def at(i: Int, s: String): Int = rate * i + s.length
  def at_:=(v: Int, i: Int, s: String): Seq[Tweak] = Tweaks.byValue(rate := v * i, other := s.length)
  @node(tweak = true) def scaled: Double = rate * 1.5
  def scaled_:=(d: Double): Seq[Tweak] = Tweaks.byValue(total := d.toInt)
  @node(tweak = true) def nothing: Int = 1
  def nothing_:=(i: Int): Seq[Tweak] = Nil
  @node def report: String = s"$rate $other $total ${at(2, "ab")} $scaled $nothing"
}
@entity trait HasAlias { @node(tweak = true) def alias: String = target; def alias_:=(s: String): Seq[Tweak] = Tweaks.byValue(target := s + "~"); @node(tweak = true) def target: String = "t" }
@entity class Aliased extends HasAlias
@entity class Realiased extends HasAlias { @node(tweak = true) override def alias: String = "own"; override def alias_:=(s: String): Seq[Tweak] = Tweaks.byValue(target := s + "!") }
@entity class Unhandled extends HasAlias { @node(tweak = true) override def alias: String = "own " + target }
@entity object Global { @node(tweak = true) def g: Int = h; def g_:=(i: Int): Seq[Tweak] = Tweaks.byValue(h := i * 2); @node(tweak = true) def h: Int = 1 }
class HasInner { @entity class In { @node(tweak = true) def a: Int = b; def a_:=(i: Int): Seq[Tweak] = Tweaks.byValue(b := i + 100); @node(tweak = true) def b: Int = 1 } }
object Meet {
  private val latch = new java.util.concurrent.CountDownLatch(2)
  def arrive(): Boolean = { latch.countDown(); latch.await(2, java.util.concurrent.TimeUnit.SECONDS) }
}

object Main {
  def show(n: String)(v: => Any): Unit = println(s"### $n = ${try v catch { case t: Throwable => "THROWS " + t }}")
  def infos(e: Entity) = { val i = e.$info; (i.getClass.getSimpleName, i.toString, i.isStorable, i.parents.map(_.toString).toList, i.properties.map(p => p.name + ":" + p.getClass.getSimpleName + ":" + p.isTweakable).toList.sorted.mkString(" ")) }
  @entersGraph def run(): Unit = {
    val a = new Desk("a"); val b = new Desk("b")
    val t = a.Trade(1)
    show("nodes")((t.price, t.label, t.add(5), t.seen, a.Trade.two.label, a.Alone(4).twice, a.NoArgs().hello))
    show("cached")((t.fresh eq t.fresh, t.fresh eq a.Trade(1).fresh, t.fresh eq b.Trade(1).fresh))
    show("concurrent")(t.met)
    show("tweak one")((`given`(t.price := 7)(t.label), `given`(t.price := 7)(a.Trade(2).label), `given`(a.Trade(1).price := 7)(t.label), `given`(b.Trade(1).price := 7)(t.label), t.label))
    show("tweak the property")((`given`(a.Trade.price := 7)((t.label, a.Trade(2).label)), `given`(a.Trade.price := 7)(b.Trade(1).label)))
    show("one info for all outer instances")((a.Trade.price eq b.Trade.price, a.Trade.info eq b.Trade.info, t.$info eq a.Trade.info))
    show("equal")((t == a.Trade(1), t.hashCode == a.Trade(1).hashCode, (t: Any) == b.Trade(1), t == a.Trade(2)))
    show("equal without a reference to the outer class")((a.Alone(1) == a.Alone(1), (a.Alone(1): Any) == b.Alone(1), a.NoArgs() == a.NoArgs(), (a.NoArgs(): Any) == b.NoArgs(), (a.Square(): Any) == b.Square(), a.Square() == a.Square()))
    val shapes = List[a.Shape](a.Square(), a.Cube())
    show("overrides")((shapes.map(_.text), `given`(a.Shape.sides := 9)(shapes.map(_.text)), `given`(a.Cube.sides := 9)(shapes.map(_.text)), a.Cube().faces))
    val o = new Outside
    show("extends an inner entity of the parent")((o.Special().text, `given`(o.Shape.sides := 1)(o.Special().text), `given`(o.Special.sides := 2)(o.Special().text)))
    show("entity object")((a.Totals.all, b.Totals.all, `given`(a.Totals.rate := 5)((a.Totals.all, b.Totals.all)), (a.Totals: Any) == b.Totals, a.Totals == a.Totals))
    show("in an object")((a.Inside.Deep(1).owner, `given`(a.Inside.Deep.m := 5)((a.Inside.Deep(1).owner, b.Inside.Deep(1).owner)), (a.Inside.Deep(1): Any) == b.Inside.Deep(1)))
    val l1 = new a.Level
    show("two levels")((l1.Deeper().y, `given`(l1.Deeper.x := 5)(l1.Deeper().y), l1.Deeper() == l1.Deeper(), (l1.Deeper(): Any) == new a.Level().Deeper()))
    val box = new Box("s"); val item = box.Item(1)
    show("generic outer class")((item.both, item.list(Nil), `given`(item.get := "z")(item.both)))
    show("outer trait")((new MixedIn(1).Part(1).sum, MixedObject.Part(1).sum, (new MixedIn(1).Part(1): Any) == MixedObject.Part(1)))
    val book = Book("bk"); val page = book.Page(3)
    show("entity in an entity")((page.text, `given`(book.pages := 1, page.words := 2)(page.text), Appendix("ap").Page(1).text, page == book.Page(3), page == Book("bk").Page(3)))
    show("class in an object")(new Holder.C(4).InC().kk)
    for (e <- List[Entity](t, a.Alone(1), a.NoArgs(), a.Square(), a.Cube(), o.Special(), a.Totals, a.Inside.Deep(1), l1.Deeper(), item, MixedObject.Part(1), page, Appendix("x"))) show("info of " + e.getClass.getName)(infos(e))
    show("linked")(List[NodeTaskInfo](a.Square.sides, a.Cube.sides, o.Special.sides).map(i => Option(i.matchOn()).map(_.map(_.toString).toList)))
    show("metadata")(List[Entity](t, a.Totals).map(e => Option(e.getClass.getAnnotation(classOf[optimus.platform.annotations.internal.EntityMetaDataAnnotation])).map(a => (a.isObject, a.isTrait, a.isStorable))))

    val r = Rates(2)
    show("no tweak")(r.report)
    show("handler")(`given`(r.total := 50)(r.report))
    show("handler with arguments")(`given`(r.at(3, "xyz") := 4)(r.report))
    show("handler that calls a handler")(`given`(r.scaled := 20.0)(r.report))
    show("handler without tweaks")(`given`(r.nothing := 3)(r.report))
    show("other instance")(`given`(Rates(3).total := 50)(r.report))
    show("nested given")(`given`(r.total := 50) { `given`(r.rate := 1)(r.report) })
    show("handler in a trait")(List[HasAlias](Aliased(), Realiased(), Unhandled()).map(e => (e.alias, `given`(e.alias := "x")((e.alias, e.target)))))
    show("handler in an object")(`given`(Global.g := 4)((Global.g, Global.h)))
    val in = new HasInner().In()
    show("handler in an inner entity")(`given`(in.a := 4)((in.a, in.b)))
    show("handler flags")(List[Entity](r, Aliased(), Unhandled(), Global, in).map(_.$info.properties.filter(p => p.asInstanceOf[NodeTaskInfo].hasTweakHandler).map(p => p.entityInfo + "." + p.name + ":" + p.getClass.getSimpleName).toList.sorted))
    show("by name")(`given`(r.total :*= 3)(r.report))
  }
  def main(a: Array[String]): Unit = { EvaluationContext.initializeWithoutRuntime(); run() }
}
