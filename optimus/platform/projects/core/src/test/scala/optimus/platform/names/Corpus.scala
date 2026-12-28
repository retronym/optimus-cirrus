/*
 * Morgan Stanley makes this available to you under the Apache License, Version 2.0 (the "License").
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0.
 * See the NOTICE file distributed with this work for additional information regarding copyright ownership.
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package optimus.platform.names

import optimus.platform._
import optimus.platform.storable.Entity

/** One type for each way a class can be named: by nesting, by kind of definition, and by how it is spelled. */
package object corpus {
  class InPackageObject
  type AliasOfNested = corpus.Holder.In
  type AliasOfList[T] = List[T]
}

package corpus {

  @embeddable final case class TopLevel(i: Int, s: String)
  @embeddable final case class Box[T](value: T)
  @embeddable final case class Fields(`odd-name`: Int, in: Holder.In, opt: Option[Holder.In], box: Box[Int])

  object Holder {
    @embeddable final case class In(n: Int)
    @embeddable case object Leaf
    final case class Plain(n: Int)
    trait Trait
    object Module
    object Deep {
      @embeddable final case class Deeper(n: Int)
    }
    object Colour extends Enumeration {
      val Red, Green = Value
    }
    @entity class NestedEntity(val n: Int)
  }

  object Day extends Enumeration {
    type Day = Value
    val Mon, Tue = Value
  }

  class Outer {
    class Inner
  }

  class `odd-class`
  class +++
  class $dollar

  @embeddable sealed trait Tree
  object Tree {
    @embeddable final case class Node(left: Tree, right: Tree) extends Tree
    @embeddable final case class Labelled[T](label: T) extends Tree
    @embeddable case object Empty extends Tree
  }
  @embeddable sealed trait SubTree extends Tree
  @embeddable final case class Outside(n: Int) extends SubTree
  @embeddable case object OutsideObject extends SubTree
  @embeddable final case class `Odd-Leaf`(n: Int) extends SubTree

  @stored @entity trait HasName { val name: String }
  @stored @entity class Person(val name: String, val address: TopLevel, val tree: Tree) extends HasName {
    @node(tweak = true) def age: Int = 1
    @node def greeting(to: String): String = name + to
    @node def boxes: Option[Seq[Box[Holder.In]]] = None
  }
  @entity object Singleton {
    @node def answer: Int = 42
  }

  /** Every kind of type that a stored field can have. */
  @stored @entity class AllFields(
      val boolean: Boolean,
      val byte: Byte,
      val char: Char,
      val double: Double,
      val float: Float,
      val int: Int,
      val long: Long,
      val short: Short,
      val string: String,
      val unit: Unit,
      val bigDecimal: BigDecimal,
      val javaInt: java.lang.Integer,
      val uuid: msjava.base.util.uuid.MSUuid,
      val chainedId: optimus.breadcrumbs.ChainedID,
      val instant: java.time.Instant,
      val duration: java.time.Duration,
      val period: java.time.Period,
      val localDate: java.time.LocalDate,
      val localTime: java.time.LocalTime,
      val offsetTime: java.time.OffsetTime,
      val zonedDateTime: java.time.ZonedDateTime,
      val zoneId: java.time.ZoneId,
      val year: java.time.Year,
      val yearMonth: java.time.YearMonth,
      val javaEnum: java.util.concurrent.TimeUnit,
      val nestedJavaEnum: java.lang.Thread.State,
      val scalaEnum: Day.Day,
      val nestedScalaEnum: Holder.Colour.Value,
      val entity: Person,
      val entityTrait: HasName,
      val nestedEntity: Holder.NestedEntity,
      val embeddable: TopLevel,
      val nestedEmbeddable: Holder.In,
      val deepEmbeddable: Holder.Deep.Deeper,
      val genericEmbeddable: Box[Int],
      val embeddableTrait: Tree,
      val embeddableObject: Holder.Leaf.type,
      val embeddableAlias: AliasOfNested,
      val product: Holder.Plain,
      val unknown: Holder.Trait,
      val unknownInPackageObject: InPackageObject,
      val unknownInner: Outer#Inner,
      val option: Option[Holder.In],
      val seq: Seq[Holder.In],
      val listAlias: AliasOfList[Holder.In],
      val set: Set[Day.Day],
      val sortedSet: scala.collection.immutable.SortedSet[Int],
      val covariantSet: CovariantSet[Int],
      val map: Map[String, Holder.In],
      val treeMap: scala.collection.immutable.TreeMap[String, Int],
      val listMap: scala.collection.immutable.ListMap[String, Int],
      val iterable: Iterable[Int],
      val array: ImmutableArray[Holder.In],
      val tuple: (Int, Holder.In),
      val tuple3: (Int, String, Option[Tree])
  )
}
