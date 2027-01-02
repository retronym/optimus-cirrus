package b
import scala.collection.{immutable => im, mutable}
case class Id(name: String)
case class Pt(x: Int, y: Int)
case class Mixed(s: String, n: Int, d: Double, b: Boolean)
case class Empty()
case class Gen[T](t: T)
sealed trait Side; case object Buy extends Side; case object Sell extends Side; case object Hold extends Side
object Day extends Enumeration { val Mon, Tue, Wed, Thu, Fri = Value }
object Outer { case class In(s: String); class Plain; object Leaf }
final class VC(val i: Int) extends AnyVal
case class CVC(i: Int) extends AnyVal
class Ser(val a: Int, var b: String) extends Serializable { lazy val c = a + 1; def f(x: Int => Int): Int = x(a); def g = f(_ + 1) }
case class SerCase(a: Int, b: String = "z")
object SerObj extends Serializable
trait Tr { def x: Int = 1; val y: Int = 2 }
class TrImpl extends Tr with Serializable
trait Show[-A] { def show: String }
class Animal; class Dog extends Animal
object Show { implicit val any: Show[Any] = new Show[Any] { def show = "any" }; implicit val str: Show[String] = new Show[String] { def show = "string" } }
class Init { val a = { Behaviour.log += "a"; 1 }; lazy val l = { Behaviour.log += "l"; 2 }; object O { Behaviour.log += "O" }; val z = { Behaviour.log += "z"; 3 }; O }
object Behaviour {
  val log = mutable.ListBuffer[String]()
  def p(k: String, v: => Any): Unit = println(k + " | " + (try String.valueOf(v) catch { case t: Throwable => "threw " + t.getClass.getName }))
  def uid(c: Class[_]) = java.io.ObjectStreamClass.lookup(c).getSerialVersionUID
  def ov(x: Any) = "Any"; def ov(x: Double) = "Double"; def ov(x: Long) = "Long"
  def main(args: Array[String]): Unit = {
    val yes = args.isEmpty; val i = 1; val d = 2.5; val l = 3L
    p("hash case class ref field", Id("a").hashCode)
    p("hash case class primitives", Pt(1, 2).hashCode)
    p("hash case class mixed", Mixed("a", 1, 2.0, true).hashCode)
    p("hash case class empty", Empty().hashCode)
    p("hash case class generic", Gen(1).hashCode + "," + Gen("a").hashCode)
    p("hash case object", Buy.hashCode)
    p("hash enumeration value", Day.Fri.hashCode)
    p("hash case value class", CVC(5).hashCode)
    p("hash value class", new VC(5).hashCode)
    p("hash tuple", ("a", 1).hashCode + "," + (1, 2).hashCode)
    p("hash collections", List(1, 2).hashCode + "," + Set("a", "b").hashCode + "," + Map(1 -> "a").hashCode + "," + Vector(Id("q")).hashCode)
    p("hash Some/Right/None", Some("a").hashCode + "," + Right("a").hashCode + "," + None.hashCode)
    p("order Set case class ref", (1 to 12).map(n => Id("k" + n)).toSet)
    p("order Set case class prim", (1 to 12).map(n => Pt(n, n * 7)).toSet)
    p("order Map tuple", (1 to 12).map(n => (n, "v" + n) -> n).toMap)
    p("order Map string", (1 to 12).map(n => ("key" + n) -> n).toMap)
    p("order mutable.HashMap", mutable.HashMap((1 to 12).map(n => Id("k" + n) -> n): _*))
    p("order mutable.HashSet", mutable.HashSet((1 to 12).map(n => Pt(n, n)): _*))
    p("order Set case objects", Set[Side](Buy, Sell, Hold) ++ Set[Side](Sell))
    p("order HashSet case objects", im.HashSet[Side](Buy, Sell, Hold))
    p("order groupBy", (1 to 20).toList.groupBy(n => Gen("g" + n % 7)).keys)
    p("order Set of classes", im.HashSet[String](classOf[Outer.In].getName, classOf[Pt].getName, Outer.Leaf.getClass.getName))
    p("widen if", if (yes) i else d)
    p("widen if literal", if (yes) 1 else 2.5)
    p("widen match", args.length match { case 0 => i; case _ => d })
    p("widen List", List(i, d))
    p("widen List literal", List(1, 2.5))
    p("widen Seq long", Seq(i, l))
    p("widen Map values", Map("a" -> i, "b" -> d))
    p("widen getOrElse", Option.empty[Double].getOrElse(i))
    p("widen some getOrElse", Option(d).getOrElse(0))
    p("widen overload if", ov(if (yes) i else d))
    p("widen inferred val if", { val w = if (yes) i else d; w })
    p("widen inferred def match", { def w = args.length match { case 0 => i; case _ => d }; w })
    p("widen inferred val list head", { val xs = List(i, d); xs.head })
    p("widen fold", { val m = Map("a" -> i, "b" -> d); m("a").toString })
    p("widen equality in set", Set[Any](1, 1.0, 1L).size)
    p("implicit contravariant", implicitly[Show[String]].show)
    p("class name nested", classOf[Outer.In].getName + " " + classOf[Outer.In].getSimpleName)
    p("class name anonymous", (new Tr {}).getClass.getName)
    p("class name lambda", { val f = (x: Int) => x + 1; f.toString.takeWhile(_ != '/') })
    p("toString function", ((x: Int) => x).toString.takeWhile(c => c != '$' && c != '/'))
    p("toString companion", SerCase.toString)
    p("companion is Function2", (SerCase: Any).isInstanceOf[Function2[_, _, _]])
    p("serialVersionUID class", uid(classOf[Ser]))
    p("serialVersionUID case class", uid(classOf[SerCase]))
    p("serialVersionUID case class prim", uid(classOf[Pt]))
    p("serialVersionUID module", uid(SerObj.getClass))
    p("serialVersionUID trait impl", uid(classOf[TrImpl]))
    p("serialVersionUID Enumeration", uid(Day.getClass))
    p("declared fields order", classOf[Ser].getDeclaredFields.map(_.getName).mkString(","))
    p("declared methods sorted", classOf[Ser].getDeclaredMethods.map(_.getName).sorted.mkString(","))
    p("module fields", Day.getClass.getDeclaredFields.map(_.getName).sorted.mkString(","))
    p("init order", { new Init; log.mkString(",") })
    p("stack method names", { def f(xs: List[Int]) = xs.map(n => new Throwable().getStackTrace.head.getMethodName); f(List(1)).head })
    p("interpolator float", s"${1.0f} ${1e10} ${100.0}")
    p("sum mixed", List(0.1, 0.2, 0.3).sum + i)
    p("integer division", i / 2 * d)
    p("eq boxed any", (1: Any) == (1L: Any))
    p("string plus", "a" + 1 + 'c' + null)
    p("sorted tuples", List((2, "b"), (1, "z"), (1, "a")).sorted)
    p("productIterator", Mixed("a", 1, 2.0, true).productIterator.mkString(","))
    p("product names", Mixed("a", 1, 2.0, true).productElementNames.mkString(","))
  }
}
