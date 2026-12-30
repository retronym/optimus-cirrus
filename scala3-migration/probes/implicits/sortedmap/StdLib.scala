import scala.collection.{BuildFrom, immutable}

case class Key(i: Int) // has no Ordering

/** The standard library's own `BuildFrom` implicits. The sorted one is resolved on both. Without an `Ordering`, 2.13 reports an error and Scala 3 builds a `Map`. */
object Main {
  class From[F, A] { def go[That](implicit b: BuildFrom[F, A, That]): BuildFrom[F, A, That] = b }
  def main(args: Array[String]): Unit =
    println(new From[immutable.SortedMap[Int, Int], (Int, Int)].go.newBuilder(immutable.SortedMap(1 -> 1)).result().getClass.getSimpleName)
}
