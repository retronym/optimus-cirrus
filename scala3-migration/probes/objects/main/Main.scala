package eobj
import optimus.platform._
import eobj.Api._
import optimus.graph.NodeTaskInfo

@entity trait Pricing {
  @node(tweak = true) def spread: Int = 1
  @node def quoted: Int = spread + 100
}
@entity object Settings {
  @node def base(i: Int): Int = i * 10
  @node(tweak = true) def rate: Int = 3
  @node def total(i: Int): Int = base(i) + rate
  @node private def hidden: Int = 9
  @node def seen: Int = hidden + 1
  @async def later(i: Int): Int = total(i) + 1
  @node def list[A](a: A): List[A] = List(a)
  @node def fresh: Object = new Object
  @node def freshFor(i: Int): Object = new Object
  @node def met: Boolean = List(1, 2).apar.map(i => meet(i)).forall(identity)
  @node def meet(i: Int): Boolean = Meet.arrive("obj")
  val label = "x"
  val atInit = base(4)
  def plain = label + "!"
}
@entity object Market extends Pricing {
  @node override def quoted: Int = super.quoted + 1000
}
object Outer { @entity object Inner { @node def deep: Int = 7; @node(tweak = true) def knob: Int = 1; @node def both: Int = deep + knob } }
@entity abstract class Fee {
  @node(tweak = true) def fee: Int = 1
  @node(tweak = true) def text: Any = "any"
  @node def plain: Int = 5
  @node def cost: Int = fee * 2 + plain
}
@entity class Flat extends Fee
object Flat { val early = Flat().cost }
@entity class Extra extends Fee {
  @node(tweak = true) override def fee: Int = 20
  @node(tweak = true) override def text: Any = "string"
  @node override def plain: Int = 6
  @node private def secret: Int = 1
}
@entity class Most extends Extra { @node(tweak = true) override def fee: Int = 300 }
@entity class Pair[A](val a: A, val b: Int) {
  def this(a: A) = this(a, 7)
  @node def sum: Int = b + 1
  @node def through[R](f: A => R @node): R = f(a)
}
object Pair { def apply(s: String, t: String): String = s + t }
@entity class Hidden private (val n: Int) { @node def n2: Int = n * 2 }
object Hidden { def make(i: Int): Hidden = Hidden(i) }
@entity class Both(val n: Int) { @node def twice: Int = n * Both.knob; @node(tweak = true) def rate: Int = 1 }
@entity object Both extends Pricing { @node def shared: Int = 5; @node(tweak = true) def knob: Int = 2; @node def all: Int = shared + knob + make.rate; def make = Both(3) }
@entity object Vals extends Pricing {
  @node val v: Int = f + 1
  @node def f: Int = 4
  @node(tweak = true) val w: String = "w" + v
  @node val x: Seq[Int] = Seq(v)
  @node private val y: Int = 8
  val plain = 3
  @node def sum: Int = v + plain + y
  @node def text: String = w + x.mkString
}
class Holder(k: Int) { @entity class Both(val n: Int) { @node(tweak = true) def rate: Int = k }; @entity object Both { @node(tweak = true) def knob: Int = k * 2; @node val kept: Int = k + knob; @node def all: Int = knob + make.rate + kept; def make = Both(3) } }
object Meet {
  private val latch = new java.util.concurrent.CountDownLatch(2)
  def arrive(tag: String): Boolean = { latch.countDown(); latch.await(2, java.util.concurrent.TimeUnit.SECONDS) }
}

object Main {
  def show(n: String)(v: => Any): Unit = println(s"### $n = ${try v catch { case t: Throwable => "THROWS " + t }}")
  @entersGraph def run(): Unit = {
    show("nodes")((Settings.base(2), Settings.rate, Settings.total(2), Settings.seen, Settings.later(2), Settings.list("a")))
    show("node called while the object starts")(Settings.atInit)
    show("ordinary members")((Settings.label, Settings.plain))
    show("tweak")((`given`(Settings.rate := 50)(Settings.total(2)), Settings.total(2)))
    show("cached")((Settings.fresh eq Settings.fresh, Settings.freshFor(1) eq Settings.freshFor(1), Settings.freshFor(1) eq Settings.freshFor(2)))
    show("concurrent")(Settings.met)
    show("inherited")((Market.spread, Market.quoted, `given`(Market.spread := 5)(Market.quoted)))
    show("nested")((Outer.Inner.both, `given`(Outer.Inner.knob := 5)(Outer.Inner.both)))
    show("object and class of the same name")((Both.shared, Both.all, Both(4).twice, Both.make == Both(3), Both.quoted, `given`(Both.knob := 10)((Both.all, Both(4).twice)), `given`(Both.rate := 7)((Both.all, Both(1).rate))))
    show("class info")((Both.info.getClass.getSimpleName, Both.info.properties.map(_.name).toList.sorted, Both.make.$info eq Both.info, Both.$info eq Both.info))
    show("node vals")((Vals.v, Vals.w, Vals.x, Vals.sum, Vals.text, `given`(Vals.w := "tweaked")((Vals.w, Vals.text)), Vals.w))
    show("node val fields")(Vals.getClass.getDeclaredFields.map(f => (f.getName, java.lang.reflect.Modifier.isStatic(f.getModifiers))).filter(_._1.endsWith("$impl")).toList.sorted)
    show("inside a class")({ val h = new Holder(3); val g = new Holder(4); (h.Both.all, g.Both.all, `given`(h.Both.knob := 1)((h.Both.all, g.Both.all)), h.Both(1).rate, h.Both.info.properties.map(_.name).toList, h.Both.$info.properties.map(_.name).toList.sorted) })
    for (e <- Seq[optimus.platform.storable.Entity](Settings, Market, Outer.Inner, Both, Vals)) {
      val i = e.$info
      show("info")((i.getClass.getSimpleName, i.toString, i.isStorable, i.properties.map(p => (p.name, p.getClass.getSimpleName, p.isTweakable)).toList.sortBy(_._1).mkString(" ")))
      show("parents")(i.parents.map(_.toString).toList)
      show("metadata")(Option(e.getClass.getAnnotation(classOf[optimus.platform.annotations.internal.EntityMetaDataAnnotation])).map(a => (a.isObject, a.isTrait, a.isStorable)))
    }
    val fees = List[Fee](Flat(), Extra(), Most())
    show("overrides")(fees.map(f => (f.fee, f.cost)))
    show("property tweak on the parent")(`given`(Fee.fee := 1000)(fees.map(f => (f.fee, f.cost))))
    show("property tweak in the middle")(`given`(Extra.fee := 2000)(fees.map(_.fee)))
    show("property tweak on the child")(`given`(Most.fee := 3000)(fees.map(_.fee)))
    show("instance tweak through the parent type")(`given`(fees.last.fee := 7)(fees.map(_.fee)))
    show("node called while the companion starts")(Flat.early)
    for (f <- fees) show("info of " + f)(f.$info.properties.map(p => (p.name, p.entityInfo.toString, p.getClass.getSimpleName)).toList.mkString(" "))
    show("linked")(List[NodeTaskInfo](Flat.info.propertyMetadata("fee"), Extra.fee, Extra.text, Extra.plain, Most.fee).map(i => Option(i.matchOn()).map(_.map(_.toString).toList)))
    show("creation methods")((Pair("x", 1).sum, Pair("y").sum, Pair("p", "q"), Pair.uniqueInstance("z").b, Hidden.make(4).n2))
    show("generic entity equality")((Pair("x", 1) == Pair("x", 1), Pair("x", 1) == Pair("x", 2), (Pair("x", 1): Any) == Hidden.make(1)))
    show("node function parameter")(Pair(3, 1).through(asNode((i: Int) => Settings.base(i))))
    show("identity")((Settings == Settings, (Settings: Any) == Market, Settings.toString))
    show("node names")(List(NodeOf(Settings), NodeOf(Market)))
  }
  private def NodeOf(e: AnyRef) = e.getClass.getDeclaredFields.map(_.getName).filter(_.endsWith("_info")).sorted.toList
  def main(a: Array[String]): Unit = { EvaluationContext.initializeWithoutRuntime(); run() }
}
