import scala.collection.{BuildFrom, immutable}
import immutable.SortedMap

/** Maps a sorted map through the `BuildFrom` implicits of `scala_compat`, as `.apar.map` does. The first line has to be the same on both compilers.
  * The second differs: the keys have no `Ordering`, so 2.13 builds an `Iterable` of all pairs, and Scala 3 a `Map`, which has one for each key. See SORTEDMAP.md. */
object SortedMaps {
  class Marker[A, CC <: Iterable[A]](c: CC) { def map[B, That](f: A => B)(implicit cbf: BuildFrom[CC, B, That]): That = cbf.fromSpecific(c)(c.iterator.map(f)) }
  class Key(val s: String); object Key { implicit val ordering: Ordering[Key] = Ordering.by(_.s) }
  case class Parity(i: Int)
  def main(args: Array[String]): Unit = {
    import optimus.scalacompat.collection._
    val m = new Marker[(Int, Int), SortedMap[Int, Int]](SortedMap((1 to 9).map(i => i -> i): _*))
    val sorted = m.map { case (k, v) => new Key("k" + (9 - k)) -> v }
    println(sorted.getClass.getSimpleName + ": " + sorted.iterator.map(_._1.s).mkString(" "))
    val noOrdering: Any = m.map { case (k, v) => Parity(k % 2) -> v }
    println("no Ordering: " + (noOrdering match { case m: Map[_, _] => s"Map of ${m.size}"; case i: Iterable[_] => s"Iterable of ${i.size}" }))
  }
}
