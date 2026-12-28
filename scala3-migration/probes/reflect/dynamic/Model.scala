package d
import scala.annotation.meta.getter
class mark(val s: String = "dflt") extends scala.annotation.StaticAnnotation
case class Leaf(n: Int, name: String)
case class Opts(i: Option[Int], l: Option[Long], s: Option[String], xs: Seq[Long], m: Map[String, Int])
case class Dflt(a: Int, b: Int = 7, c: List[String] = List("x"))
case class LazyC(a: Int) { lazy val twice: Int = a * 2; val extra: Int = a + 1 }
case class LazyOnly(a: Int, b: String) { lazy val twice: Int = a * 2 }
case class TwoCtors(a: Int, b: String) { def this(s: String) = this(s.length, s) }
case class Marked(@(mark @getter)("k") a: Int, b: Int)
case class Op(`a-b`: Int, `type`: String)
case class Poly[T](t: T, ts: List[T])
sealed trait Day
object Day { case object Mon extends Day; case object Tue extends Day; case object Wed extends Day; case object Aaa extends Day }
object Color extends Enumeration { val Red, Green = Value; val Blue = Value("bleu") }
case class HasEnum(c: Color.Value, d: Int)
class Holder { case class In(x: Int); object Obj { val v = 1 } }
trait Inner { @mark class E(val q: Int); object E { def make = 1 } }
object InnerImpl extends Inner
