package optimus.platform.datatest
import java.util.concurrent.atomic.AtomicInteger
import optimus.platform._

@embeddable final case class Quote(price: Double, name: String, f: Float)
@embeddable final case class Pair[A, B](a: A, b: B) { override def toString = "p" }
@embeddable final case class Big(list: List[Int], on: Boolean)
@stable final case class Tag(id: Int, @notPartOfIdentity note: String, d: Double)
@stable final case class Every(a: Boolean, b: Byte, c: Short, d: Char, e: Int, f: Long, g: Float, h: Double, i: String, j: Option[Int], k: Array[Int])
@stable final case class Named(n: Null, s: String)
final case class Usual(price: Double)
@embeddable final case class Same @node() private[datatest] (n: Int, s: String)
object Same { def of(n: Int): Same = Same(n, "of") }
@embeddable final case class Kept @node() (n: Double)
@entity class Prices(val k: Int) { @node def next(q: Quote): Int = { Values.runs.incrementAndGet(); k }; @node def usual(q: Usual): Int = { Values.runs.incrementAndGet(); k }; @node def tagged(t: Tag): String = t.note }
class Loader(val n: Int) {
  @async @givenAnyRuntimeEnv lazy val value: Int = { Values.runs.incrementAndGet(); Work.slow(n) }
  @async @givenAnyRuntimeEnv lazy val inferred = List(n, n)
}
object Lazies { @async @givenAnyRuntimeEnv lazy val one: String = { Values.runs.incrementAndGet(); "one" } }
@entity object Work {
  @node def slow(n: Int): Int = n * 2
  @node def reads(l: Loader): Int = l.value + l.inferred.size
  @node def callsHidden: Int = Effects.hidden()
}
object Effects {
  @impure def plain(): Int = 1
  def hidden(): Int = plain()
  @impure @async def waits(): Int = Work.slow(3)
  @impure def inferred = "s"
}
@entity class Start(val s: Int) { @node(tweak = true) val a: Int = s; val b: Int = a + 1; val c: Int = List(1).map(_ + a).sum; def d: Int = this.a }
@inline @entity trait Shared { def n: Int }
@entity class Uses(val n: Int) extends Shared
@entity class Counter(val n: Int) { @impure def next(): Int = n + 1 }
/** Async lazy vals start from the scenario of the runtime environment. */
class Clockwork extends RuntimeEnvironment(null, null) { override private[optimus] def initialRuntimeScenarioStack(ss: ScenarioStack, at: java.time.Instant): ScenarioStack = ss }
sealed abstract class Colour(val code: Int)
object Colour { case object Red extends Colour(3); case object Green extends Colour(1); object Blue extends Colour(2); val other = 1 }
object Values {
  val runs = new AtomicInteger
  def show(n: String)(v: => Any): Unit = println(s"### $n = ${try v catch { case t: Throwable => "THROWS " + t.getClass.getSimpleName }}")
  def count(v: => Any): Any = { val b = runs.get; val r = v; (r, runs.get - b) }
  val nan = Double.NaN
  @entersGraph def run(): Unit = {
    show("NaN")((Quote(nan, "a", Float.NaN) == Quote(nan, "a", Float.NaN), Usual(nan) == Usual(nan), Quote(0.0, "a", 1) == Quote(-0.0, "a", 1)))
    show("NaN as a key")({ val p = Prices(1); (count { p.next(Quote(nan, "a", 1)); p.next(Quote(nan, "a", 1)) }, count { p.usual(Usual(nan)); p.usual(Usual(nan)) }) })
    show("type parameters")((Pair(1, nan) == Pair(1, nan), Pair("a", 2) == Pair("a", 2), Pair("a", 2) == Pair("b", 2), Pair(1, 1L) == Pair(1, 1), (Pair(1, 2): Any) == "x"))
    show("null")((Pair(null, 1) == Pair(null, 1), Pair(null, 1) == Pair("a", 1), Pair(1, 2) == null, Named(null, null).hashCode))
    show("hash codes")((Quote(1.5, "a", 2).hashCode, Pair(1, "b").hashCode, Big(List(1, 2), true).hashCode, Tag(1, "x", 2.5).hashCode, Tag(0, null, 0).hashCode))
    show("every type")({ val a = Array(1); val e = Every(true, 1, 2, 'c', 4, 5L, 6f, 7.0, "i", Some(1), null); (e == e.copy(), e == e.copy(h = 8), e == e.copy(d = 'x'), e == e.copy(k = a), e.hashCode) })
    show("not part of identity")((Tag(1, "a", 2) == Tag(1, "b", 2), Tag(1, "a", 2).hashCode == Tag(1, "b", 2).hashCode, Tag(1, "a", 2) == Tag(2, "a", 2), Set(Tag(1, "a", 2), Tag(1, "b", 2)).size))
    show("same node for both")({ val p = Prices(2); (p.tagged(Tag(1, "a", 2)), p.tagged(Tag(1, "b", 2))) })
    show("one instance")((Same(1, "a") eq Same(1, "a"), Same.of(2) eq Same.of(2), Same(1, "a") eq Same(1, "b"), Same(1, "a").copy(s = "b") eq Same(1, "b"), Quote(1, "a", 1) eq Quote(1, "a", 1), Kept(-0.0) eq Kept(0.0), 1 / Kept(-0.0).n))
    show("one instance after serialization")({ val b = new java.io.ByteArrayOutputStream; val o = new java.io.ObjectOutputStream(b); o.writeObject((Same(5, "z"), Tag(1, "q", 3), Quote(1, "b", 2))); o.close()
      val (s, t, q) = new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(b.toByteArray)).readObject().asInstanceOf[(Same, Tag, Quote)]; (s eq Same(5, "z"), t == Tag(1, "q", 3), q.hashCode == Quote(1, "b", 2).hashCode, t.note) })
    show("lazy")({ val l = new Loader(4); (count((l.value, l.value, l.inferred)), count(Work.reads(new Loader(7))), count((Lazies.one, Lazies.one))) })
    show("lazy members")(classOf[Loader].getDeclaredMethods.map(_.getName).filter(n => n.startsWith("value") || n.startsWith("inferred")).filterNot(n => n.contains("compute") || n.contains("INIT")).toList.sorted)
    show("inlined entity")((classOf[storable.InlineEntity].isAssignableFrom(classOf[Shared]), classOf[storable.InlineEntity].isAssignableFrom(classOf[Counter])))
    show("initializer that refers to a tweakable val") { `given`(Start.a := 10) { val x = Start(2); (x.a, x.b, x.c, x.d) } }
    show("objects by field")(optimus.utils.CaseObjectExtractor.extractFieldValueToCaseObjects[Int, Colour](_.code).toList.sortBy(_._1).map(p => p._1 -> p._2.getClass.getSimpleName))
    show("impure")((Effects.plain(), Effects.hidden(), Effects.waits(), Effects.inferred, Counter(1).next()))
    show("impure called by a node through another method")(Work.callsHidden)
  }
  def main(a: Array[String]): Unit = { EvaluationContext.initialize(UntweakedScenarioState(new Clockwork)); run(); System.exit(0) }
}
