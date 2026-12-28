package enest
import optimus.platform._
import optimus.platform.annotations.withLocationTag
import enest.Api._
import optimus.platform.storable.Entity
import Main.{infos, show}

class Sub extends Lib("sub") {
  @entity class More(n: Int) extends Base(n) { @node(tweak = true) override def v: Int = 100 }
}
object User {
  @entersGraph def run(): Unit = {
    val a = new Lib("a"); val b = new Lib("b"); val s = new Sub
    show("lib: companion starts")(Lib.early)
    show("lib: equal")((a.Fin(1) == a.Fin(1), (a.Fin(1): Any) == b.Fin(1), a.quiet(1) == a.quiet(1), a.quiet(1) == b.quiet(1), a.Friend(1) == a.Friend(1), (a.Friend(1): Any) == b.Friend(1)))
    val g = a.Gen("x")
    show("lib: generic")((g.get, g.pair(1), `given`(g.get := "z")(g.pair(2)), `given`(a.Gen.size := 9)(g.size), (g: Any) == b.Gen("x"), infos(g)))
    val d = a.Dep(1)
    show("lib: dependent types")((d.same("a")("a"), d.ordered(1, 2), infos(d)))
    show("lib: separate subclass")((s.More(1).text, `given`(s.Base.v := 5)(s.More(1).text), `given`(a.Base.v := 6)((s.More(1).text, s.Base(1).text)), `given`(s.More.v := 7)((s.More(1).text, s.Base(1).text)), infos(s.More(1))))
    show("lib: linked")(Option(s.More.v.matchOn()).map(_.map(_.toString).toList))
    val t = a.Two(1)
    show("lib: constructors")((t.sum, a.Two("abc").sum, a.Two(1, 2).sum, t.nv, `given`(t.nv := 50)(t.nv), t.later(1), a.Two.uniqueInstance(1) == t, t == a.Two(1), infos(t)))
    val h = Holding("h"); val e = h.InCase(1)
    show("lib: case class")((e.v, `given`(Holding("h").InCase(1).v := "z")(e.v), h, h.copy(s = "i").InCase(1).v, e == Holding("h").InCase(1), e == Holding("i").InCase(1)))
    val r = new Service { type Out = String; def out = "out" }
    show("lib: abstract type")((r.Run(1).result, infos(r.Run(1))))
    val p = new epkg.InPkg(3)
    show("lib: package object")((p.E(1).v, `given`(p.E.v := 9)(p.E(2).v), infos(p.E(1))))
    val y = ByName(1)
    show("lib: tweaks by name")((y.byName, y.byValue, y.twice, y.bound, y.sibling, y.inner, y.handled,
      `given`(Tweaks.byName(y.rate := y.other + 10))(`given`(y.other := 5)(y.rate)), `given`(Tweaks(y.rate := y.other + 10))(`given`(y.other := 5)(y.rate)), `given`(y.rate := y.other + 10)(`given`(y.other := 5)(y.rate))))
    val q = Defaults(1); val r2 = new MoreDefaults
    show("lib: default arguments")((q.add(1), q.add(1, 1), `given`(q.rate := 9)(q.add(1)), q.pair("x")(), `given`(q.rate := 9)(q.pair("x")()), r2.m(), (r2: PlainDefaults).m(), new EvenMoreDefaults().m(),
      Defaults(), `given`(DefaultRates.start := 40)(Defaults())))
    val c = Tagged(1); import Tags.text
    show("lib: location tags")((c.made, c.tag, c.bare, c.option, c.list, c.block, c.node, text(c.tag.withDerivedTag()), TaggedObject.x, TaggedObject.y))
    show("lib: location tags compared")((c.made == c.again, c.made == Tagged(1).made, c.made == Tagged(2).made))
    show("lib: in an object only")((Lib.Static(1).v, infos(Lib.Static(1))))
  }
  def main(args: Array[String]): Unit = { Main.main(args); run() }
}

@entity class ByName(val n: Int) {
  @node(tweak = true) def rate: Int = 2
  @node(tweak = true) def other: Int = n
  @node def sum: Int = rate * 100 + other
  @node def byName: Int = `given`(Tweak.byName(rate := other + 10)) { `given`(other := 5) { sum } }
  @node def byValue: Int = `given`(Tweak.byValue(rate := other + 10)) { `given`(other := 5) { sum } }
  @node def twice: Int = { val t = Tweaks.byName(rate := other + 10, other := 7); `given`(t) { sum } + `given`(other := 6) { `given`(t.take(1)) { sum } } }
  @node def bound: Int = `given`(other := 3) { `given`(Tweak.bind(rate := other + 10)) { `given`(other := 5) { sum } } }
  @node def sibling: Int = `given`(Tweak.byName(rate :+= other), Tweak.byValue(other := 5)) { sum }
  @node def inner: Int = `given`(Tweak.byName(rate := `given`(other := other + 1) { other })) { `given`(other := 5) { sum } }
  @node(tweak = true) def total: Int = rate + other
  def total_:=(t: Int): Seq[Tweak] = Tweaks.byValue(rate := t - 1, other := 1)
  @node def handled: Int = `given`(total := 50) { sum }
}

@entity object DefaultRates { @node(tweak = true) def start: Int = 4 }
@entity class Defaults(val n: Int = DefaultRates.start) {
  @node(tweak = true) def rate: Int = n + 1
  @node def add(x: Int, y: Int = rate): Int = x * 100 + y
  @node def pair[T](x: T, y: Int = rate)(z: Int = y + rate): (T, Int) = (x, y * 100 + z)
}
trait PlainDefaults { def m(a: Int = 1): Int = a }
class MoreDefaults extends PlainDefaults { override def m(a: Int = DefaultRates.start): Int = a * 10 }
class EvenMoreDefaults extends MoreDefaults { override def m(a: Int = 3): Int = a * 100 }

object Tags {
  def text(t: LocationTag): String = (t.line, t.column, t.name.stripSuffix("$impl"), t.sourceFile.replaceAll(".*/", ""), t.containing, t.derivedTags.map(text), t.extraParams).toString
  @withLocationTag def make[T](n: Int)(s: String): (Any, Int, String) = (null, n, s)
  def make$LT[T](tag: LocationTag, n: Int)(s: String): (Any, Int, String) = (text(tag), n, s)
  @withLocationTag def bare: Any = null
  def bare(tag: LocationTag): Any = text(tag)
  @withLocationTag def soft(n: Int): Any = null
  def soft$LT(tag: LocationTag, n: Int): Any = text(tag)
  def soft$nonRT(n: Int): Any = s"soft $n"
}
@entity class Tagged(val k: Int) {
  val made: Any = Tags.make[Int](1)("s"); val again: Any = Tags.make[Int](1)("s")
  val tag: LocationTag = LocationTag.getTag()
  val bare: Any = Tags.bare
  val option: Any = Option(3).map(i => (i, Tags.soft(i)))
  val list: Any = List(1, 2).map(i => Tags.soft(i))
  val block: Any = { val t = LocationTag.getTag(); Tags.text(t) }
  @node val node: Any = Tags.soft(5)
  override def toString: String = s"Tagged($k)"
}
@entity object TaggedObject { val x: Any = Tags.soft(3); def y: Any = Tags.soft(4) }
