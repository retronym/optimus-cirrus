/** The two implicits of `MapBuildFromImplicits`, on types with the inheritance of the collections. run.sh varies this file. */
object Main {
  trait MOps[K, V, +CC[_, _]]
  trait SOps[K, V, +CC[_, _]] extends MOps[K, V, CMap]
  trait CMap[K, V] extends MOps[K, V, CMap]
  trait CSorted[K, V] extends CMap[K, V] with SOps[K, V, CSorted]
  trait IMap[K, V] extends CMap[K, V] with MOps[K, V, IMap]
  trait ISorted[K, V] extends IMap[K, V] with CSorted[K, V] with SOps[K, V, ISorted]

  trait BF[-From, -A, +C] { def name: String }
  def bf[F, A, C](n: String): BF[F, A, C] = new BF[F, A, C] { def name = n }
  trait Ord[K]; implicit val ord: Ord[Int] = null

  trait Low {
  }
  trait Implicits extends Low {
    implicit def sorted[CC[X, Y] <: CSorted[X, Y] with SOps[X, Y, CC], K0, V0, K, V](implicit o: Ord[K]): BF[CC[K0, V0], (K, V), CC[K, V]] = bf("sorted")
    implicit def general[CC[X, Y] <: IMap[X, Y] with MOps[X, Y, CC], K0, V0, K, V]: BF[CC[K0, V0], (K, V), CC[K, V]] = bf("general")
  }
  object Implicits extends Implicits; import Implicits._

  class Search[From, A] { def go[That](implicit b: BF[From, A, That]): String = b.name }
  def main(args: Array[String]): Unit = println(new Search[ISorted[Int, Int], (Int, Int)].go)
}
