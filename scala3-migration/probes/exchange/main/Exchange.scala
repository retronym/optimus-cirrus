package optimus.exchange
import java.io._
import java.nio.file._
import optimus.platform._
import optimus.platform.relational._
import optimus.platform.relational.dal.persistence.{DalRelTreeDecoder, DalRelTreeEncoder}
import optimus.platform.relational.persistence.RelationTreeMessage
import optimus.platform.relational.tree.TypeInfo
import optimus.platform.storable._
import scala.collection.immutable.ListMap

@embeddable final case class Money(amount: Int, currency: String)
@embeddable sealed trait Status
object Status { @embeddable case object Open extends Status; @embeddable final case class Closed(by: String) extends Status }
@stored @entity class Desk(@key val name: String, @indexed val size: Int) { @node(tweak = true) def rate: Int = 3; @node def scaled: Int = size * rate }
@stored @entity class Deal(@key val id: Int, val desk: Desk, val money: Money, val status: Status)
@entity object Calc { @node(tweak = true) def base: Int = 7 }
final case class PlainCase(a: Int, b: String)
@SerialVersionUID(1L) final case class DeclaredCase(a: Int, b: Option[String])
class PlainClass(val a: Int) extends Serializable { private val b = a + 1; lazy val c: Int = b + 1; override def toString = s"PlainClass($a,$c)" }
@SerialVersionUID(1L) class DeclaredClass(val a: Int) extends Serializable { private val b = a + 1; lazy val c: Int = b + 1; override def toString = s"DeclaredClass($a,$c)" }
@SerialVersionUID(1L) trait HasVal extends Serializable { val fromTrait: String = "t" }
@SerialVersionUID(1L) class DeclaredWithTrait(val a: Int) extends HasVal { override def toString = s"DeclaredWithTrait($a,$fromTrait)" }
@SerialVersionUID(1L) class DeclaredWithShared(val a: Int) extends Serializable { private var b = a + 1; def sum = List(1).map(_ + b).sum; override def toString = s"DeclaredWithShared($a,$sum,${DeclaredWithShared.peek(this)})" }
object DeclaredWithShared { def peek(d: DeclaredWithShared) = d.b }
@SerialVersionUID(1L) class DeclaredWithQualified(val a: Int) extends Serializable { private[exchange] var b = a + 1; override def toString = s"DeclaredWithQualified($a,${DeclaredWithQualified.peek(this)})" }
object DeclaredWithQualified { def peek(d: DeclaredWithQualified) = d.b }
object Color extends Enumeration { val Red, Green = Value }
case object Marker

object Values {
  def desk = Desk("a", 2)
  val increment: Int => Int = i => i + 1
  @entersGraph def java: Seq[(String, () => Any)] = Seq[(String, () => Any)](
    "library: Some" -> (() => Some(1)), "library: Left" -> (() => Left("l")), "library: Right" -> (() => Right(1)), "library: Success" -> (() => scala.util.Success(2)),
    "library: Tuple2" -> (() => (1, "x")), "library: List" -> (() => List(1, 2)), "library: Vector" -> (() => Vector(1, 2)), "library: Map" -> (() => Map(1 -> 2)),
    "library: HashMap" -> (() => (1 to 9).map(i => i -> i).toMap), "library: Set" -> (() => (1 to 9).toSet), "library: ListMap" -> (() => ListMap(1 -> 2)), "library: Range" -> (() => 1 to 3),
    "library: BigDecimal" -> (() => BigDecimal("1.5")), "library: BigInt" -> (() => BigInt(5)), "library: TreeMap" -> (() => scala.collection.immutable.TreeMap(2 -> 1, 1 -> 2)),
    "library: TreeSet" -> (() => scala.collection.immutable.TreeSet(2, 1)), "library: range of Long" -> (() => 1L to 3L), "library: BitSet" -> (() => scala.collection.immutable.BitSet(1, 2)),
    "library: mutable.TreeMap" -> (() => scala.collection.mutable.TreeMap(1 -> 2)), "library: Symbol" -> (() => Symbol("a")), "library: Failure" -> (() => scala.util.Failure(new RuntimeException("x"))),
    "library: Duration" -> (() => scala.concurrent.duration.Duration(5, "seconds")), "library: Enumeration" -> (() => Color.Green), "library: mutable.Map" -> (() => scala.collection.mutable.Map(1 -> 2)),
    "library: ClassTag" -> (() => scala.reflect.ClassTag(classOf[Money])),
    "optimus: Seq" -> (() => Seq(1, 2).map(_ + 1)), "optimus: TypeInfo" -> (() => implicitly[TypeInfo[Money]]), "optimus: TypeInfo of pair" -> (() => implicitly[TypeInfo[(Money, Int)]]),
    "optimus: property info" -> (() => Desk.rate), 
    "optimus: entity object" -> (() => Calc), "optimus: pickled" -> (() => optimus.platform.pickling.PickledProperties(Map[String, Any]("a" -> 1, "b" -> Seq("x")))),
    "user: entity" -> (() => desk), "user: entity with parts" -> (() => Deal(1, desk, Money(1, "AUD"), Status.Closed("me"))), "user: embeddable" -> (() => Money(1, "AUD")),
    "user: embeddable object" -> (() => Status.Open), "user: case class" -> (() => PlainCase(1, "x")), "user: case class, declared" -> (() => DeclaredCase(1, Some("x"))),
    "user: class" -> (() => new PlainClass(1)), "user: class, declared" -> (() => new DeclaredClass(1)), "user: class with private var shared, declared" -> (() => new DeclaredWithShared(1)), "user: class with private[p] var shared, declared" -> (() => new DeclaredWithQualified(1)), "user: class with trait val, declared" -> (() => new DeclaredWithTrait(1)),
    "user: case object" -> (() => Marker), "user: function" -> (() => increment), "user: tweak" -> (() => Tweaks.byValue(Desk.rate := 5).head),
    "user: in-memory query" -> (() => optimus.platform.relational.serialization.QueryBuilder.of(from(Seq(DeclaredCase(1, None))).filter(_.a == 1).element)))
  def queries: Seq[(String, () => Query[_])] = Seq[(String, () => Query[_])](
    "query: filter" -> (() => from(Desk).filter(d => d.size == 2)), "query: map" -> (() => from(Desk).map(d => (d.name, d.size + 1))), "query: property" -> (() => from(Desk).map(d => d.name)),
    "query: sort" -> (() => from(Deal).sortBy(d => d.id)), "query: join" -> (() => from(Deal).innerJoin(from(Desk)).on((a, b) => a.id == b.size)), "query: group" -> (() => from(Desk).groupBy(d => d.size)),
    "query: option" -> (() => from(Desk).filter(d => Set(1, 2).contains(d.size))), "query: through reference" -> (() => from(Deal).filter(d => d.desk.name == "a")))
}

object Main {
  def show(v: Any): String = v match {
    case f: Function1[_, _] if f.getClass.getName.startsWith("optimus.exchange") => "function giving " + f.asInstanceOf[Int => Any](1)
    case d: Deal => s"Deal(${d.id}, ${show(d.desk)}, ${d.money}, ${d.status})"
    case d: Desk => s"Desk(${d.name}, ${d.size}, ${d.scaled})"
    case b: optimus.platform.relational.serialization.QueryBuilder[_] => "query of " + Query.execute(b.build).toList
    case t: Tweak => "tweak of " + t.target.propertyInfo.name
    case m: scala.collection.Map[_, _] => m.getClass.getSimpleName.replaceAll("Map\\d", "Map") + m.toList.map(_.toString).sorted.mkString("(", ",", ")")
    case s: Set[_] => s.toList.map(_.toString).sorted.mkString("Set(", ",", ")")
    case o => String.valueOf(o).replaceAll("@[0-9a-f]+", "@")
  }
  /** The lambda of the last operator: the part of a query that is sent as a relation tree. */
  def lambda(q: Query[_]) = q.element.asInstanceOf[optimus.platform.relational.tree.MethodElement].methodArgs.map(_.param).collect { case f: optimus.platform.relational.tree.FuncElement => f }.last
  def attempt(f: => String): String = try f catch { case t: Throwable =>
    val c = Iterator.iterate(t)(_.getCause).takeWhile(_ != null).toList.last
    s"FAILS ${c.getClass.getSimpleName}: ${String.valueOf(c.getMessage).takeWhile(_ != '\n').replaceAll("-?\\d{6,}", "N").take(170)}" }
  @entersGraph def write(dir: Path): Unit = {
    Values.java.foreach { case (n, v) => println(s"### $n = " + attempt {
      val out = new ByteArrayOutputStream; val o = new ObjectOutputStream(out); val x = v(); o.writeObject(x); o.close(); Files.write(dir.resolve(n.replaceAll("\\W+", "_")), out.toByteArray); show(x) }) }
    Values.queries.foreach { case (n, q) => println(s"### $n = " + attempt { val b = new DalRelTreeEncoder().encode(lambda(q())).toByteArray; Files.write(dir.resolve(n.replaceAll("\\W+", "_")), b); s"${b.length} bytes, ${b.toSeq.hashCode}" }) }
  }
  /** With `lenient`, ignores the serialVersionUID and still reads the fields that the writer had. */
  class In(b: Array[Byte], lenient: Boolean) extends ObjectInputStream(new ByteArrayInputStream(b)) {
    override def readClassDescriptor(): ObjectStreamClass = {
      val d = super.readClassDescriptor()
      if (lenient) try { val f = classOf[ObjectStreamClass].getDeclaredField("suid"); f.setAccessible(true); f.set(d, ObjectStreamClass.lookupAny(Class.forName(d.getName)).getSerialVersionUID: java.lang.Long) } catch { case _: ClassNotFoundException => }
      d
    }
  }
  @entersGraph def read(dir: Path, lenient: Boolean): Unit = {
    Values.java.foreach { case (n, _) => val f = dir.resolve(n.replaceAll("\\W+", "_")); if (Files.exists(f)) println(s"### $n = " + attempt(show(new In(Files.readAllBytes(f), lenient).readObject()))) }
    Values.queries.foreach { case (n, _) => val f = dir.resolve(n.replaceAll("\\W+", "_")); if (Files.exists(f)) println(s"### $n = " + attempt {
      val e = new DalRelTreeDecoder().decode(RelationTreeMessage(Files.readAllBytes(f))); val b = new DalRelTreeEncoder().encode(e).toByteArray; s"${b.length} bytes, ${b.toSeq.hashCode}" }) }
  }
  def main(a: Array[String]): Unit = {
    EvaluationContext.initializeWithoutRuntime(); val dir = Paths.get(a(1)); Files.createDirectories(dir)
    if (a(0) == "write") write(dir) else read(dir, a(0) == "lenient"); System.exit(0)
  }
}
