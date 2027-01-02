import scala.collection.{BuildFrom, MapOps, SortedMap, SortedMapOps, immutable}

/** The same on the real collections, with the signatures of `MapBuildFromImplicits`. `Map` is `immutable.Map`, from `Predef`; `SortedMap` is `collection.SortedMap`. */
trait Low {
  implicit def toIterable[K0, V0, A]: BuildFrom[Map[K0, V0], A, immutable.Iterable[A]] = BuildFrom.buildFromIterableOps[immutable.Iterable, (K0, V0), A]
}
trait Implicits extends Low {
  implicit def sorted[CC[X, Y] <: SortedMap[X, Y] with SortedMapOps[X, Y, CC, _], K0, V0, K: Ordering, V]: BuildFrom[CC[K0, V0], (K, V), CC[K, V]] = BuildFrom.buildFromSortedMapOps
  implicit def general[CC[X, Y] <: Map[X, Y] with MapOps[X, Y, CC, _], K0, V0, K, V]: BuildFrom[CC[K0, V0], (K, V), CC[K, V]] = BuildFrom.buildFromMapOps
}
object Implicits extends Implicits

case class Parity(i: Int) // has no Ordering

object Main {
  class Marker[A, CC <: Iterable[A]](c: CC) { def map[B, That](f: A => B)(implicit cbf: BuildFrom[CC, B, That]): That = cbf.fromSpecific(c)(c.iterator.map(f)) }
  def show(a: Any): String = a match { case m: Map[_, _] => s"${if (m.isInstanceOf[SortedMap[_, _]]) "SortedMap" else "Map"} of ${m.size}"; case i: Iterable[_] => s"Iterable of ${i.size}" }
  def main(args: Array[String]): Unit = {
    import Implicits._
    val m = new Marker[(Int, Int), immutable.SortedMap[Int, Int]](immutable.SortedMap((1 to 9).map(i => i -> i): _*))
    println(show(m.map { case (k, v) => -k -> v }) + "; key without an Ordering: " + show(m.map { case (k, v) => Parity(k % 2) -> v }))
  }
}
