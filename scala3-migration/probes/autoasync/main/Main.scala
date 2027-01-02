package autoasync

import optimus.platform._
import optimus.platform.annotations._
import Api._
import scala.collection.immutable.{SortedMap, SortedSet}

case class Point(x: Int, y: Int)
class Counter { var n = 0; def bump(i: Int): Int = { n += i; n } }

@entity object Nodes {
  @node def twice(i: Int): Int = i * 2
  @node def even(i: Int): Boolean = i % 2 == 0
  @node def upTo(i: Int): Seq[Int] = (1 to i).toList
  @async def next(i: Int): Int = i + 1
  @node(tweak = true) def rate: Int = 3
  @node(tweak = true) def scaled(i: Int): Int = i * rate
}
import Nodes._

object Variants {
  def run(f: Int => Int): String = "plain " + f(1)
  def run$NF(f: NodeFunction1[Int, Int]): String = "node " + f(1)
  def lazily(x: => Int): String = "plain " + x
  def lazily$NF(x: NodeFunction0[Int]): String = "node " + x()
  def both(name: String)(f: (Int, Int) => Int)(x: => Int): String = s"plain $name " + f(1, x)
  def both$NF(name: String)(f: NodeFunction2[Int, Int, Int])(x: NodeFunction0[Int]): String = s"node $name " + f(1, x())
  def generic[A, B](a: A)(f: A => B): String = "plain " + f(a)
  def generic$NF[A, B](a: A)(f: NodeFunction1[A, B]): String = "node " + f(a)
  def none(f: Int => Int): String = "plain " + f(1)
}

@entity object Cases {
  val xs: Seq[Int] = List(1, 2, 3, 4)
  @node def map: Seq[Int] = xs.map(twice(_))
  @node def forYield: Seq[Int] = for (x <- xs) yield scaled(x) + 1
  @node def nested: Seq[Int] = for (x <- xs; y <- upTo(x)) yield twice(x) * y
  @node def flatMap: Seq[Int] = xs.flatMap(upTo(_))
  @node def filters: (Seq[Int], Seq[Int]) = (xs.filter(even(_)), xs.filterNot(even(_)))
  @node def find: Option[Int] = xs.find(x => twice(x) > 4)
  @node def tests: (Boolean, Boolean, Int) = (xs.exists(even(_)), xs.forall(even(_)), xs.count(even(_)))
  @node def groupBy: List[(Boolean, Seq[Int])] = xs.groupBy(even(_)).toList.sortBy(_._1)
  @node def minMax: (Int, Int) = (xs.minBy(x => twice(x) % 5), xs.maxBy(x => twice(x) % 5))
  @node def ofMap: Map[Int, Int] = Map(1 -> 2, 3 -> 4).map { case (k, v) => (twice(k), v) }
  @node def mapToSeq: List[Int] = Map(1 -> 2, 3 -> 4).map { case (k, v) => twice(k) + v }.toList.sorted
  @node def filterMap: Map[Int, Int] = Map(1 -> 2, 4 -> 4).filter { case (k, _) => even(k) }
  @node def ofSet: Set[Int] = Set(1, 2, 3).map(x => twice(x) / 4)
  @node def sorted: SortedSet[Int] = SortedSet(1, 2, 3).map(x => -twice(x))
  @node def sortedMap: SortedMap[Int, Int] = SortedMap(1 -> 2, 3 -> 4).map { case (k, v) => (-twice(k), v) }
  @node def vector: Vector[String] = Vector(1, 2).map(x => "a" + twice(x))
  @node def range: Seq[Int] = (1 to 3).map(x => twice(x))
  @node def fold: Int = xs.foldLeft(1)((a, x) => next(a) + twice(x))
  @node def loop: Int = { val c = new Counter; xs.foreach(x => c.bump(twice(x))); c.n }
  @node def ofVar: Seq[Int] = { var n = 0; xs.map { x => n += x; twice(n) } }
  @node def ofUnsafe: Seq[Int] = { val c = new Counter; xs.map(x => twice(c.bump(x))) }
  @node def ofAsync: Seq[Int] = xs.map(next(_))
  @node def ofCase: Seq[Point] = xs.map(x => Point(twice(x), x).copy(y = 7))
  @node def ofTry: Seq[Int] = xs.map(x => try twice(x) catch { case e: IllegalStateException => 0 })
  @node def explicitly: (Seq[Int], Seq[Int], Seq[Int]) = (xs.apar.map(twice(_)), xs.aseq.map(twice(_)), xs.asyncOff.map(twice(_)))
  @node def plain: Seq[Int] = xs.map(_ * 2)
  @node def innermost: Seq[Seq[Int]] = xs.map(x => List(x, 5).map(y => scaled(y) + x))
  @node def tweaks: Int = xs.map(x => Tweaks.byValue(Nodes.scaled(x) := 7)).size
  @node def tweaksOfNodes: Int = xs.map(x => Tweaks.byValue(Nodes.scaled(twice(x)) := twice(x))).size
  @node def anonymous: Seq[Int] = xs.map(x => new Object { val y = twice(x); def z: Int = y }.hashCode * 0)
  @node def options: (Option[Int], Option[Int], Int, Boolean) = (Some(1).map(twice(_)), Option(3).flatMap(x => if (even(x)) Some(x) else None), None.getOrElse(twice(4)), Some(2).exists(even(_)))
  @node def inOption: Seq[Option[Int]] = xs.map(x => Option(x).map(twice(_)))
  @node def getOrElse: Int = Map(1 -> 2).getOrElse(5, twice(5))
  @node def variants: List[String] = { import Variants._; List(run(twice(_)), run(_ + 1), lazily(twice(3)), lazily(3), both("b")((a, b) => twice(a) + b)(4), both("c")(_ + _)(twice(4)), both("d")(_ + _)(4), generic(5)(x => twice(x)), generic(5)(_ + 1), none(twice(_))) }
}

trait Outer {
  object Inner { @node def sum(xs: Seq[Int]): Int = { val f = asNode((x: Int) => twice(x)); xs.apar.map(x => f(x) + twice(x)).sum } }
}
object Outer extends Outer

object Main {
  def main(args: Array[String]): Unit = { EvaluationContext.initializeWithoutRuntime(); run() }
  @entersGraph def run(): Unit = {
    def show(n: String)(v: => Any): Unit = println(s"### $n = ${try v catch { case e: Throwable => "THROWS " + e.toString.linesIterator.next() }}")
    show("map")(Cases.map); show("for")(Cases.forYield); show("nested")(Cases.nested); show("flatMap")(Cases.flatMap); show("filters")(Cases.filters); show("find")(Cases.find)
    show("tests")(Cases.tests); show("groupBy")(Cases.groupBy); show("minMax")(Cases.minMax); show("map of a map")(Cases.ofMap); show("map to a seq")(Cases.mapToSeq); show("filter of a map")(Cases.filterMap)
    show("set")(Cases.ofSet.toList.sorted); show("sorted set")(Cases.sorted); show("sorted map")(Cases.sortedMap); show("vector")((Cases.vector, Cases.vector.getClass.getSimpleName)); show("range")(Cases.range)
    show("fold")(Cases.fold); show("loop")(Cases.loop); show("nested object")(Outer.Inner.sum(List(1, 2))); show("var")(Cases.ofVar); show("unsafe")(Cases.ofUnsafe); show("async")(Cases.ofAsync); show("case class")(Cases.ofCase); show("try")(Cases.ofTry)
    show("explicit")(Cases.explicitly); show("plain")(Cases.plain); show("innermost")(Cases.innermost); show("options")(Cases.options); show("in option")(Cases.inOption); show("anonymous class")(Cases.anonymous); show("tweaks")((Cases.tweaks, Cases.tweaksOfNodes)); show("getOrElse")(Cases.getOrElse)
    Cases.variants.zipWithIndex.foreach { case (v, i) => show("variant " + i)(v) }
    show("tweaked")(`given`(Nodes.rate := 10)((Cases.forYield, Cases.innermost)))
  }
}
