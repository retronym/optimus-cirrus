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
package optimus.platform.versioning

import optimus.breadcrumbs.ChainedID
import optimus.datatype.PIIElement
import optimus.platform._
import optimus.platform.annotations.internal.EntityMetaDataAnnotation
import optimus.platform.cm.Knowable
import optimus.platform.pickling.TypeDesc
import optimus.platform.storable._
import optimus.platform.versioning.{RegisteredFieldType => F}
import msjava.base.util.uuid.MSUuid

import java.{lang => jl}
import java.{time => jt}
import scala.collection.immutable.ListMap
import scala.collection.immutable.SortedSet
import scala.collection.immutable.TreeMap

/**
 * How a stored shape names a type, worked out from its descriptor. The names are in stored data, so the answers must never
 * change. VersioningUtilsBase has the same rules for types that a macro sees; the order of the tests has to be the same.
 */
private[optimus] object RegisteredFieldTypeOf {
  // None of these can be extended
  private val exact: Map[Class[_], F] = Map(
    classOf[Boolean] -> F.Boolean,
    classOf[jl.Boolean] -> F.Boolean,
    classOf[Byte] -> F.Byte,
    classOf[jl.Byte] -> F.Byte,
    classOf[Char] -> F.Char,
    classOf[jl.Character] -> F.Char,
    classOf[Double] -> F.Double,
    classOf[jl.Double] -> F.Double,
    classOf[Float] -> F.Float,
    classOf[jl.Float] -> F.Float,
    classOf[Int] -> F.Int,
    classOf[jl.Integer] -> F.Int,
    classOf[Long] -> F.Long,
    classOf[jl.Long] -> F.Long,
    classOf[Short] -> F.Short,
    classOf[jl.Short] -> F.Short,
    classOf[String] -> F.String,
    classOf[Unit] -> F.Unit,
    classOf[scala.runtime.BoxedUnit] -> F.Unit
  )

  private val monomorphic: List[(Class[_], F)] = List(
    classOf[BigDecimal] -> F.BigDecimal,
    classOf[MSUuid] -> F.MsUuid,
    classOf[ChainedID] -> F.ChainedID,
    classOf[MSUnique] -> F.MsUnique
  )

  private val time: List[(Class[_], F)] = List(
    classOf[jt.Instant] -> F.Instant,
    classOf[jt.Period] -> F.Period,
    classOf[jt.ZonedDateTime] -> F.ZonedDateTime,
    classOf[jt.Duration] -> F.Duration,
    classOf[jt.YearMonth] -> F.YearMonth,
    classOf[jt.Year] -> F.Year,
    classOf[jt.LocalDate] -> F.LocalDate,
    classOf[jt.LocalTime] -> F.LocalTime,
    classOf[jt.OffsetTime] -> F.OffsetTime,
    classOf[jt.ZoneId] -> F.ZoneId
  )

  def apply(desc: TypeDesc): RegisteredFieldType = desc.form match {
    case TypeDesc.Wildcard(_, high) => apply(high)
    case _                          => known(desc)
  }

  // @entity leaves no trace in the running program, but the plugin adds this annotation with it. The hand-written base
  // classes have the annotation without @entity.
  private def isEntity(c: Class[_]): Boolean =
    c.isAnnotationPresent(classOf[EntityMetaDataAnnotation]) && !entityBases(c)
  private val entityBases = Set[Class[_]](classOf[Entity], classOf[InlineEntity], classOf[EntityImpl])

  private def known(d: TypeDesc): F = {
    val name = d.form match {
      case TypeDesc.ValueClass(erasedName) => erasedName
      case _ if d.cls == classOf[Object]   => "java.lang.Object" // also Any and AnyVal
      case _                               => d.name
    }
    val args = d.args
    // The annotations that count are those of the erasure, so a value class has none
    val embeddable = if (d.form.isInstanceOf[TypeDesc.ValueClass]) null else d.cls.getAnnotation(classOf[embeddable])

    def is(c: Class[_]): Boolean = d.conformsTo(c)
    def arg(i: Int): F = apply(args(i))
    def of(c: Class[_], arity: Int): Boolean = args.size == arity && is(c)
    def among(types: List[(Class[_], F)]): Option[F] = types.collectFirst { case (c, f) if is(c) => f }

    // These conform to everything, so the first test decides
    if (name == "scala.Nothing" || name == "scala.Null") F.Boolean
    else if (isEntity(d.cls)) F.EntityReference(name)
    // @event leaves no trace in the running program
    else if (is(classOf[BusinessEvent]) && d.cls != classOf[BusinessEvent]) F.BusinessEventReference(name)
    else if (embeddable ne null) {
      if (embeddable.customPickling != classOf[Void]) F.Unknown(name) else F.Embeddable(name)
    } else if (of(classOf[ReferenceHolder[_]], 1)) F.ReferenceHolder(args.head.name)
    else
      d.bounds
        .collectFirst(exact)
        .orElse(among(monomorphic))
        .getOrElse {
          if (is(classOf[jl.Enum[_]])) F.JavaEnum(name)
          else if (is(classOf[Enumeration#Value])) F.ScalaEnum(name)
          else if (is(classOf[PIIElement[_]])) F.PIIElement(name)
          else if (of(classOf[(_, _)], 2)) F.Tuple2(arg(0), arg(1))
          else if (of(classOf[(_, _, _)], 3)) F.Tuple3(arg(0), arg(1), arg(2))
          else if (of(classOf[(_, _, _, _)], 4)) F.Tuple4(arg(0), arg(1), arg(2), arg(3))
          else if (of(classOf[(_, _, _, _, _)], 5)) F.Tuple5(arg(0), arg(1), arg(2), arg(3), arg(4))
          else if (of(classOf[(_, _, _, _, _, _)], 6)) F.Tuple6(arg(0), arg(1), arg(2), arg(3), arg(4), arg(5))
          else if (of(classOf[(_, _, _, _, _, _, _)], 7))
            F.Tuple7(arg(0), arg(1), arg(2), arg(3), arg(4), arg(5), arg(6))
          else if (of(classOf[(_, _, _, _, _, _, _, _)], 8))
            F.Tuple8(arg(0), arg(1), arg(2), arg(3), arg(4), arg(5), arg(6), arg(7))
          else if (of(classOf[(_, _, _, _, _, _, _, _, _)], 9))
            F.Tuple9(arg(0), arg(1), arg(2), arg(3), arg(4), arg(5), arg(6), arg(7), arg(8))
          else if (of(classOf[(_, _, _, _, _, _, _, _, _, _)], 10))
            F.Tuple10(arg(0), arg(1), arg(2), arg(3), arg(4), arg(5), arg(6), arg(7), arg(8), arg(9))
          else among(time).getOrElse(collection(name, d, of, arg))
        }
  }

  private def collection(name: String, d: TypeDesc, of: (Class[_], Int) => Boolean, arg: Int => F): F =
    if (of(classOf[ListMap[_, _]], 2)) F.ListMap(arg(0), arg(1))
    else if (of(classOf[TreeMap[_, _]], 2)) F.TreeMap(arg(0), arg(1))
    else if (of(classOf[Map[_, _]], 2)) F.Map(arg(0), arg(1))
    else if (of(classOf[Option[_]], 1)) F.Option(arg(0))
    else if (of(classOf[Compressed[_]], 1)) F.Compressed(arg(0))
    else if (d.cls.isArray && d.args.size == 1) F.Array(arg(0))
    else if (of(classOf[ImmutableArray[_]], 1)) F.ImmutableArray(arg(0))
    else if (of(classOf[Seq[_]], 1)) F.Seq(arg(0))
    else if (of(classOf[CovariantSet[_]], 1)) F.CovariantSet(arg(0))
    else if (of(classOf[SortedSet[_]], 1)) F.SortedSet(arg(0))
    else if (of(classOf[Set[_]], 1)) F.Set(arg(0))
    else if (of(classOf[Iterable[_]], 1)) F.Collection(arg(0), name)
    else if (of(classOf[Knowable[_]], 1)) F.Knowable(arg(0))
    else if (d.conformsTo(classOf[Product])) F.Product(name)
    else F.Unknown(name)
}
