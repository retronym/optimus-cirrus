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
package optimus.platform.pickling

import optimus.platform._
import optimus.platform.cm.Knowable
import optimus.platform.names.corpus._
import optimus.platform.storable._
import optimus.platform.versioning.RegisteredFieldType
import optimus.platform.versioning.runtime.TypeInfoRuntime
import optimus.reflect.currentMirror
import optimus.reflect.universe.{Tree => _, _}
import org.junit.Assert.assertEquals
import org.junit.Test

import java.util.concurrent.TimeUnit
import scala.collection.immutable.ListMap
import scala.collection.immutable.SortedSet
import scala.collection.immutable.TreeMap

object TypeDescTest {
  class Meter(val value: Double) extends AnyVal
  object Mixed extends Enumeration {
    class Special extends Val with Holder.Trait
  }
  trait Low
  trait Mid extends Low
  class Base extends Low
  class Layered extends Base with Holder.Trait with Mid
  class Ordered[T <: Comparable[T]](val value: T)
}

/** What a descriptor says about a type has to be what reflection says, because stored data depends on it. */
class TypeDescTest {
  import TypeDescTest._

  private val types: Seq[Type] =
    typeOf[AllFields].decls.toSeq
      .filter(m => m.isMethod && m.asMethod.isGetter)
      .map(_.typeSignature.finalResultType) ++ Seq(
      typeOf[AliasOfList[AliasOfNested]],
      typeOf[Any],
      typeOf[AnyRef],
      typeOf[Meter],
      typeOf[Option[Meter]],
      typeOf[Array[Int]],
      typeOf[Array[String]],
      typeOf[Option[_]],
      typeOf[Option[_ <: Tree]],
      typeOf[Option[_ <: Option[Int]]],
      typeOf[Map[String, _]],
      typeOf[Option[List[_]]],
      typeOf[List[Nothing]],
      typeOf[ReferenceHolder[Person]],
      typeOf[Compressed[String]],
      typeOf[Knowable[Int]],
      typeOf[Tree with Holder.Trait],
      typeOf[Holder.Trait with Product],
      typeOf[Day.Value with Holder.Trait],
      typeOf[Option[Tree with Holder.Trait]],
      typeOf[Enumeration#Value],
      typeOf[Mixed.Special],
      typeOf[Set[Day.Day]],
      typeOf[Layered],
      typeOf[Ordered[String]],
      typeOf[Entity],
      typeOf[InlineEntity],
      typeOf[Option[_ <: (Int, Holder.In)]],
      typeOf[BusinessEvent],
      typeOf[Embeddable],
      typeOf[MSUnique],
      typeOf[optimus.datatype.FullName[optimus.datatype.Classification.Client]],
      typeOf[TimeUnit],
      typeOf[java.lang.Boolean],
      typeOf[Int => String],
      typeOf[ListMap[String, Int]],
      typeOf[TreeMap[String, SortedSet[Int]]],
      typeOf[scala.collection.Seq[Int]],
      typeOf[Range],
      typeOf[(Int, Int, Int, Int)],
      typeOf[(Int, Int, Int, Int, Int)],
      typeOf[(Int, Int, Int, Int, Int, Int)],
      typeOf[(Int, Int, Int, Int, Int, Int, Int)],
      typeOf[(Int, Int, Int, Int, Int, Int, Int, Int)],
      typeOf[(Int, Int, Int, Int, Int, Int, Int, Int, Int)],
      typeOf[(Int, Int, Int, Int, Int, Int, Int, Int, Int, String)]
    )

  private def same(what: String)(reflection: Type => Any)(descriptor: Type => Any): Unit =
    assertEquals(
      what,
      "",
      types
        .map(t => (t, reflection(t), descriptor(t)))
        .collect { case (t, r, d) if r != d => s"$t: reflection says $r, the descriptor $d" }
        .mkString("\n"))

  @Test def coversEveryField(): Unit = assertEquals(55, types.indexWhere(_ =:= typeOf[Any]) - 1)

  @Test def fieldTypes(): Unit = {
    object reflection extends TypeInfoRuntime(currentMirror) {
      override protected def registeredFieldTypeOf(t: u.Type): RegisteredFieldType = t.reflectedFieldType
    }
    def answer(runtime: TypeInfoRuntime)(t: Type) = runtime.TypeOps(t.asInstanceOf[runtime.u.Type]).fieldType
    same("registered field type")(answer(reflection))(answer(TypeInfoRuntime.runtime))
  }

  @Test def keys(): Unit =
    same("pickler key")(t => PicklingReflectionUtils.extractName(t.dealias))(TypeDesc.of(_).key)

  @Test def manifests(): Unit = same("manifest")(reflectedManifest)(TypeDesc.of(_).manifest)

  /** The order decides which of two matching rules is used. Interfaces that another one implies are missing at run time. */
  @Test def superclasses(): Unit = {
    val mirror = runtimeMirror(getClass.getClassLoader)
    // Interfaces of arrays are in another order, but no rule is for one of those
    def classes(t: Type) = (if (t <:< typeOf[Array[_]]) Nil else t.baseClasses)
      .filterNot(s => s.info.isInstanceOf[RefinedType] || Set("scala.Any", "scala.AnyVal")(s.fullName))
      .map(s => mirror.runtimeClass(s.asClass): Class[_])
    def descClasses(t: Type) = TypeDesc.of(t).superclasses
    same("superclasses")(t => classes(t).filter(descClasses(t).contains))(t =>
      descClasses(t).filter(classes(t).contains))
    same("rules")(t => classes(t).filter(rules.contains))(t => descClasses(t).filter(rules.contains))
  }
  private val rules = Set[Class[_]](
    classOf[Entity],
    classOf[Enumeration#Value],
    classOf[Enum[_]],
    classOf[BusinessEvent],
    classOf[MSUnique],
    classOf[Embeddable],
    classOf[optimus.datatype.PIIElement[_]]
  )

  /** Two types with equal descriptors share a pickler. */
  @Test def equality(): Unit = {
    assertEquals(TypeDesc.of(typeOf[AliasOfNested]), TypeDesc.of(typeOf[Holder.In]))
    assertEquals(TypeDesc.of(typeOf[Option[Day.Day]]), TypeDesc.of(typeOf[Option[Day.Value]]))
    val distinct = Seq(
      typeOf[Day.Value],
      typeOf[Holder.Colour.Value],
      typeOf[Tree],
      typeOf[Tree.type],
      typeOf[Box[Int]],
      typeOf[Box[Long]],
      typeOf[Box[_]],
      typeOf[Box[_ <: Tree]])
    assertEquals(distinct.size, distinct.map(TypeDesc.of).toSet.size)
  }

  /** The bound of a type parameter can mention the parameter itself. */
  @Test def recursiveBounds(): Unit =
    assertEquals(
      classOf[Comparable[_]],
      TypeDesc.of(typeOf[Ordered[String]].typeSymbol.asClass.typeParams.head.asType.toType).cls)

  private def reflectedManifest(tpe: Type): Manifest[_] = {
    val mirror = runtimeMirror(getClass.getClassLoader)
    def ofClass(t: Type, args: List[Manifest[_]]): Manifest[_] = args match {
      case Nil          => Manifest.classType(mirror.runtimeClass(t))
      case head :: tail => Manifest.classType(mirror.runtimeClass(t), head, tail: _*)
    }
    def ofSymbol(t: Type, args: List[Manifest[_]]): Manifest[_] = t.typeSymbol.info match {
      case TypeBounds(lo, hi) => Manifest.wildcardType(loop(lo), loop(hi))
      case _                  => ofClass(t, args)
    }
    def loop(t: Type): Manifest[_] = t.dealias match {
      case RefinedType(parents, _)        => Manifest.intersectionType(parents.map(loop): _*)
      case ExistentialType(_, underlying) => ofSymbol(underlying, Nil)
      case t if t =:= typeOf[Nothing]     => Manifest.Nothing
      case t if t =:= typeOf[Any]         => Manifest.Any
      case t @ TypeRef(owner, _, _) if PicklingReflectionUtils.isScalaEnum(t) =>
        loop(PicklingReflectionUtils.getUnderlyingType(owner))
      case t @ TypeRef(_, _, args) => ofSymbol(t, args.map(loop))
      case t                       => ofClass(t, Nil)
    }
    loop(tpe)
  }
}
