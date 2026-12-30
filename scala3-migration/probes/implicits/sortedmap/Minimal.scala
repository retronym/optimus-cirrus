/** The smallest case. 2.13 resolves to `sorted`, Scala 3 to `general`. */
object Main {
  trait Ops[+C]
  trait Sorted                       // collection.SortedMap
  trait IMap extends Ops[IMap]       // immutable.Map
  trait ISorted extends IMap with Sorted // immutable.SortedMap: an Ops[IMap], not an Ops[ISorted]

  class Build[-From](val name: String)
  class Ord; implicit val ord: Ord = new Ord

  implicit def sorted[C <: Sorted](implicit o: Ord): Build[C] = new Build("sorted")
  implicit def general[C <: IMap with Ops[C]]: Build[C] = new Build("general")

  def main(args: Array[String]): Unit = println(implicitly[Build[ISorted]].name)
}
