package m
import optimus.platform._
import optimus.platform.annotations._

object Color extends Enumeration { val Red, Green = Value; val Blue = Value("bleu") }
object Color2 extends Enumeration { type Color2 = Value; val A, B = Value }
@embeddable case class Money(amount: Double, ccy: String) { val extra: Int = 1; lazy val lz: Int = 2; def twice: Double = amount * 2 }
@embeddable case class Two(a: Int, b: String) { def this(s: String) = this(s.length, s) }
@embeddable(projected = true) case class Poly[T](t: T, ts: List[T], o: Option[Map[String, T]])
trait Named { @key def name: String; def plain: Int = 1 }
@stored @entity class Trade(val id: Long, val name: String, val money: Money, private[m] val pkg: Int, private val hidden: Int, ctor: Int) extends Named {
  @indexed(unique = true) def byId: Long = id
  @indexed def byDefault: String = name
  @indexed(queryable = false, queryByEref = true) def byRef: Long = id
  @projected(indexed = true) def proj: Int = 1
  @projected(queryable = false) def projQ: Int = 1
  @valAccessor def acc: Option[Money] = Some(money)
  @key def ks: Seq[Trade] = Nil
  @key def km: Map[String, Money] = Map.empty
  @key def km2: Map[Trade, Int] = Map.empty
  @key def en: Color.Value = Color.Red
  @key def unit: Unit = ()
  @async def as: Int = 1
  @impure def im: Int = 1
  def u: Unit = ()
  def withArgs(x: Int): Int = x + ctor
  def nil(): Int = 3
  var v: Int = 4
  private[this] val pt: Int = 5
  protected val prot: Int = pt
  val byName: Seq[_ <: Trade] = Nil
}
@stored(projected = true) @entity class Sub(id2: Long) extends Trade(id2, "sub", Money(1, "x"), 1, 1, 1) { override def plain: Int = 2 }
trait Mix extends Named { val abs: Int; val tv: String = "tv"; lazy val tl: Int = 1 }
class Mixed extends Mix { val abs = 1; def name = "mixed"; type T = Int; val t: T = 1 }
@event(contained = true) class Ev(val at: java.time.Instant, val who: String)
sealed trait Shape
object Shape { case object Unit1 extends Shape; case class Circle(r: Double) extends Shape; final class Sq(val s: Int) extends Shape; sealed abstract class Deep extends Shape; case object D1 extends Deep }
object Types {
  type Alias = Option[Money]
  class Box[+A](val a: A) { val as: List[A] = List(a) }
  class Holder {
    val e: Color.Value = Color.Red; val e2: Color2.Color2 = Color2.A; val al: Alias = None; val fn: Int => String = _.toString; val tup: (Int, Money) = null
    val box: Box[Money] = null; val wild: Box[_] = null; val arr: Array[Int] = null; val tu: java.util.concurrent.TimeUnit = null; val jl: java.util.List[String] = null
    val and: Named with Shape = null; val nested: Option[List[Money]] = None; val any: Any = null; val ar: AnyRef = null; val sym: `a-b` = null
  }
  class IntBox extends Box[Int](1)
}
class `a-b`(val `x-y`: Int)
class Info[+A](val name: String) { def size: Int = 0 }
trait Fun[F[_]]
class Props[T](val t: T, val prim: Int) {
  val wild: Box2[_ <: Named] = null; val wildAny: List[_] = Nil; val two: Map[_ <: Named, _] = null; val nestedWild: List[Option[_]] = Nil
  val arr: Array[Money] = null; val arrArr: Array[Array[Int]] = null; val prims: (Double, Boolean) = null; val any: Any = null; val unit: Unit = ()
  val refined: Named { def extra: Int } = null; val both: Named with Shape = null; val single: Color.type = Color; val self: this.type = this
  val en: Color.Value = Color.Red; val alias: Types.Alias = None; val jl: java.util.List[_ <: Number] = null; val ts: List[T] = Nil
  def poly[A](a: A): List[A] = Nil; def none(): Int = 1; def over(i: Int): Int = i; def over(s: String): String = s; def +(o: Int): Int = o
}
class Box2[A](val a: A)
object Props { val over_info: Info[Money] = new Info("over"); val plain = new Info[List[Int]]("plain"); def plain(i: Int): Int = i; def plain(s: String): Int = 1 }
class Outer { class Inner(val i: Int) { def this() = this(1) }; val inner = new Inner(2) }
class Meter(val d: Double) extends AnyVal { def twice: Meter = new Meter(d * 2) }
class Metered(val m: Meter, val n: Int) { def add(o: Meter): Meter = new Meter(m.d + o.d) }
