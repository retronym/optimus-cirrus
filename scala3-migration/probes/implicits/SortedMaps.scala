import scala.collection.{BuildFrom, immutable}
import immutable.SortedMap

/** A map over a sorted map through `BuildFrom`, as `.apar.map` does. 2.13 builds a sorted map, Scala 3 one without an order. */
object SortedMaps {
  class Marker[A, CC <: Iterable[A]](c: CC) { def map[B, That](f: A => B)(implicit cbf: BuildFrom[CC, B, That]): That = cbf.fromSpecific(c)(c.iterator.map(f)) }
  class Key(val s: String); object Key { implicit val ordering: Ordering[Key] = Ordering.by(_.s) }
  def main(args: Array[String]): Unit = {
    import optimus.scalacompat.collection._
    val m = new Marker[(Int, Int), SortedMap[Int, Int]](SortedMap((1 to 9).map(i => i -> i): _*)).map { case (k, v) => new Key("k" + (9 - k)) -> v }
    println(m.getClass.getSimpleName + ": " + m.iterator.map(_._1.s).mkString(" "))
  }
}
