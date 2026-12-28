package rw

import java.io._

case class Trade(id: Int, note: String = "n") { lazy val label = s"$id-$note" }
class Counter(val start: Int, var step: Int) extends Serializable { lazy val end = start + step }
trait Req { def r = 1 }
trait Wild { _: Req => def x = r }
trait Base { def ids: Seq[Any] }
class Sub extends Base { def ids = List(1, 2); def total = ids.sum }

object Main {
  def pick(c: Boolean, i: Int, d: Double) = if (c) i else d
  def run(body: => Int) = { val f = body _; f() + f() }
  def main(args: Array[String]): Unit = {
    val i = args.length; val d = 2.5
    println(List(i, d))
    println(pick(true, i, d))
    val r = if (i == 0) i + 1 else d
    println(r)
    println(for ((a: Int, b) <- List[(Any, Int)]((1, 2), ("x", 3))) yield a + b)
    println(for { Some(x) <- List(Some(1), None); y = x + 1 } yield y)
    println((new Req with Wild).x)
    println(new Sub().total)
    println(run(3))
    println(Symbol("abc"))
    println(List(classOf[Trade], classOf[Counter]).map(ObjectStreamClass.lookup(_).getSerialVersionUID))
  }
}

/** Written by one compiler's classes and read by the other's. */
object Write { def main(a: Array[String]): Unit = {
  val o = new ObjectOutputStream(new FileOutputStream(a(0))); val c = new Counter(1, 2); c.end
  o.writeObject(List[AnyRef](Trade(7), c)); o.close()
} }
object Read { def main(a: Array[String]): Unit = {
  val List(t: Trade, c: Counter) = new ObjectInputStream(new FileInputStream(a(0))).readObject().asInstanceOf[List[AnyRef]]: @unchecked
  println(s"$t ${t.label} ${c.end} ${c.step}")
} }
