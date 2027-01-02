package ex
// Every line that must be reported ends in the lint's number. Any other report, or a missing one, fails run.sh.
import scala.language.experimental.macros
import scala.reflect.macros.blackbox

object NumericLub {
  def cond(c: Boolean, i: Int, d: Double) = { val x = if (c) i else d; x } // 20401
  def cases(n: Int, i: Int, l: Long) = n match { case 0 => i; case _ => l } // 20401
  def elems(i: Int, d: Double) = List(i, d) // 20401
  def infix(c: Boolean, i: Int, d: Double) = { val x = if (c) i + 1 else d; x } // 20401
  def block(c: Boolean, i: Int, d: Double) = { val x = if (c) { println(); i } else d; x } // 20401
  def expected(c: Boolean, i: Int, d: Double): Double = if (c) i else d
  def expectedList(i: Int, d: Double): List[Double] = List(i, d)
  def expectedArg(c: Boolean, i: Int, d: Double) = math.abs(if (c) i.toDouble else d)
  def param(i: Int) = math.sqrt(i)
  def arith(i: Int, d: Double) = i + d
  def literal(c: Boolean, d: Double) = { val x = if (c) 0 else d; x }
  def explicitly(c: Boolean, i: Int, d: Double) = { val x = if (c) i.toDouble else d; x }
}
object RefutableGenerator {
  def typed(xs: List[(Any, Int)]) = for ((a: Int, b) <- xs) yield a + b // 20402
  def literal(xs: List[(Int, Int)]) = for ((a, 1) <- xs) yield a // 20402
  def extractor(xs: List[Option[Int]]) = for (Some(a) <- xs) yield a // 20402
  def tuple(xs: List[(Int, Int)]) = for ((a, b) <- xs) yield a + b
  def sure(xs: List[Some[Int]]) = for (Some(a) <- xs) yield a
  def marked(xs: List[Option[Int]]) = for (case Some(a) <- xs) yield a
}
class Plain(val a: Int) extends Serializable // 20403
case class Row(a: Int) // 20403
class Oops extends RuntimeException // 20403
@SerialVersionUID(1L) case class Fixed(a: Int)
class NotSerial(val a: Int)
object Modules extends Serializable
class DirectComparable(val a: String) extends AnyVal with Comparable[String] { def compareTo(b: String) = a.compareTo(b) } // 20412
trait UniversalComparable[T] extends Any with Comparable[T]
class ViaTrait(val a: String) extends AnyVal with UniversalComparable[String] { def compareTo(b: String) = a.compareTo(b) }
class ViaOrdered(val a: String) extends AnyVal with Ordered[String] { def compare(b: String) = a.compareTo(b) }
class json(using: Class[_] = null, as: Int = 0) extends scala.annotation.StaticAnnotation // 20413
@json(using = classOf[String]) class UsingFirst // 20413
@json(`using` = classOf[String]) class UsingQuoted
@json(as = 1, using = classOf[String]) class UsingSecond
object Reflect {
  def tag[T: scala.reflect.runtime.universe.TypeTag](t: T) = t.toString // 20404
  def classTag[T: scala.reflect.ClassTag](t: T) = implicitly[scala.reflect.ClassTag[T]].runtimeClass
  def fields(c: Class[_]) = c.getDeclaredFields.map(_.getName) // 20405
  def name(c: Class[_]) = c.getName
  def isLambda(n: String) = n.contains("$anonfun$") // 20406
  def frame(t: Throwable) = t.getStackTrace.head.getMethodName // 20411
  def line(t: Throwable) = t.getStackTrace.head.getLineNumber
}
object Types {
  type Bad[+A, +R] = collection.IterableOps[A, Any, R] // 20407
  type AnyK[X] = Any
  type Good[+A, +R] = collection.IterableOps[A, AnyK, R]
  def some(x: List[T] forSome { type T <: AnyRef }) = x.size // 20409
  def wild(x: List[_ <: AnyRef]) = x.size
}
trait Req { def r = 1 }
trait Wild { _: Req => def x = r } // 20408
trait This { this: Req => def x = r }
trait Named { self: Req => def x = self.r }
object Macros {
  def m: Int = macro impl // 20410
  def impl(c: blackbox.Context): c.Tree = { import c.universe._; q"1" }
}
object Loops {
  def until(n: Int) = { var i = 0; do i += 1 while (i < n); i } // 20414
  def plain(n: Int) = { var i = 0; while (i < n) i += 1; i }
}
class Printed { override def toString = "p"; def toString(indent: Int) = " " * indent }
object EmptyArguments {
  def overloaded(p: Printed) = p.toString() // 20415
  def without(p: Printed) = p.toString
  def single(xs: List[Int]) = xs.toString()
  def names(xs: String*) = xs
  def none = names() // 20416
  def one = names("a")
  def spread(xs: Seq[String]) = names(xs: _*)
  def library = List[Int]()
}
object Spread {
  def infix(s: String, xs: Seq[Any]) = s format (xs: _*) // 20417
  def dotted(s: String, xs: Seq[Any]) = s.format(xs: _*)
  def create(xs: Seq[String]) = new ProcessBuilder(xs: _*)
  def afterParens(s: String, xs: Seq[Any]) = (s + s).format(xs: _*)
}
trait HasOut { type Out }
object Projection {
  def abstractType[A <: HasOut](a: A, f: A#Out => Int) = f // 20418
  def classType(f: HasOut#Out => Int) = f
  def parameter[T](a: HasOut { type Out = T }, f: T => Int) = f
}
trait Arguments {
  @deprecated private val scopes: java.util.List[String] = null // 20419
  @deprecated protected val shared: java.util.List[String] = null
  @deprecated private val name: String = null
  private val unmarked: java.util.List[String] = null
}
class ArgumentsClass { @deprecated private val scopes: java.util.List[String] = null }
