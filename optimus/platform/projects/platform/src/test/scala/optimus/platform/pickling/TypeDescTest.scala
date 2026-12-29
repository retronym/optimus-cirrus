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
import optimus.platform.annotations.nodeSync
import optimus.platform.cm.Knowable
import optimus.platform.names.corpus._
import optimus.platform.storable._
import optimus.platform.versioning.RegisteredFieldType
import optimus.platform.versioning.runtime.TypeInfoRuntime
import optimus.reflect.currentMirror
import optimus.reflect.universe.{Tree => _, _}
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertSame
import org.junit.Test

import java.util.concurrent.TimeUnit
import scala.collection.immutable.ListMap
import scala.collection.immutable.SortedSet
import scala.collection.immutable.TreeMap
import scala.util.Try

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

  final class Args[T](val args: Seq[Class[_]]) extends Pickler[T] with Unpickler[T] {
    def pickle(t: T, visitor: PickledOutputStream): Unit = ()
    @nodeSync def unpickle(pickled: Any, ctxt: PickledInputStream): T = throw new UnsupportedOperationException
  }
  @embeddable(customPickling = classOf[ByDescSpec.type]) final case class ByDesc[T](value: T)
  object ByDescSpec extends TypeDescPicklingSpec[ByDesc[Any]] {
    override def pickler(desc: TypeDesc) = new Args[ByDesc[Any]](desc.args.map(_.cls))
    override def unpickler(desc: TypeDesc) = new Args[ByDesc[Any]](desc.args.map(_.cls))
  }
  @embeddable(customPickling = classOf[KeyFirstSpec.type]) final case class KeyFirst(i: Int)
  object KeyFirstSpec extends Doubled[KeyFirst](_.i, KeyFirst(_))
  @embeddable(customPickling = classOf[FieldFirstSpec.type]) final case class FieldFirst(i: Int)
  object FieldFirstSpec extends Doubled[FieldFirst](_.i, FieldFirst(_))
  @embeddable(customPickling = classOf[ClassFirstSpec.type]) final case class ClassFirst(i: Int)
  object ClassFirstSpec extends Doubled[ClassFirst](_.i, ClassFirst(_))
  @embeddable(customPickling = classOf[TypeFirstSpec.type]) final case class TypeFirst(i: Int)
  object TypeFirstSpec extends Doubled[TypeFirst](_.i, TypeFirst(_))
  class Doubled[T](get: T => Int, make: Int => T) extends CustomPickling[T] {
    def pickle(t: T, visitor: PickledOutputStream): Unit = visitor.writeRawObject(Int.box(get(t) * 2))
    @nodeSync def unpickle(pickled: Any, ctxt: PickledInputStream): T = make(pickled.asInstanceOf[Int] / 2)
  }
  @embeddable(customPickling = classOf[ByTypeSpec.type]) final case class ByType[T](value: T)
  object ByTypeSpec extends CustomPicklingSpec[ByType[Any]] {
    private def args(tpe: Type) = tpe.typeArgs.map(currentMirror.runtimeClass(_): Class[_])
    def pickler(tpe: Type) = new Args[ByType[Any]](args(tpe))
    def unpickler(tpe: Type) = new Args[ByType[Any]](args(tpe))
  }
}

/** What a descriptor says about a type has to be what reflection says, because stored data depends on it. */
class TypeDescTest {
  import TypeDescTest._

  /** A type as reflection has it, and the descriptor that the macro wrote for it. */
  private def named[T](implicit tag: TypeTag[T], of: TypeDescOf[T]): (Type, TypeDesc) = (tag.tpe, of.desc)

  private val named: Seq[(Type, TypeDesc)] = Seq(
    named[Boolean],
    named[Byte],
    named[Char],
    named[Double],
    named[Float],
    named[Int],
    named[Long],
    named[Short],
    named[String],
    named[Unit],
    named[BigDecimal],
    named[java.lang.Integer],
    named[msjava.base.util.uuid.MSUuid],
    named[optimus.breadcrumbs.ChainedID],
    named[java.time.Instant],
    named[java.time.Duration],
    named[java.time.Period],
    named[java.time.LocalDate],
    named[java.time.LocalTime],
    named[java.time.OffsetTime],
    named[java.time.ZonedDateTime],
    named[java.time.ZoneId],
    named[java.time.Year],
    named[java.time.YearMonth],
    named[java.util.concurrent.TimeUnit],
    named[java.lang.Thread.State],
    named[Day.Day],
    named[Holder.Colour.Value],
    named[Person],
    named[HasName],
    named[Holder.NestedEntity],
    named[TopLevel],
    named[Holder.In],
    named[Holder.Deep.Deeper],
    named[Box[Int]],
    named[Tree],
    named[Holder.Leaf.type],
    named[AliasOfNested],
    named[Holder.Plain],
    named[Holder.Trait],
    named[InPackageObject],
    named[Outer#Inner],
    named[Option[Holder.In]],
    named[Seq[Holder.In]],
    named[AliasOfList[Holder.In]],
    named[Set[Day.Day]],
    named[scala.collection.immutable.SortedSet[Int]],
    named[CovariantSet[Int]],
    named[Map[String, Holder.In]],
    named[scala.collection.immutable.TreeMap[String, Int]],
    named[scala.collection.immutable.ListMap[String, Int]],
    named[Iterable[Int]],
    named[ImmutableArray[Holder.In]],
    named[(Int, Holder.In)],
    named[(Int, String, Option[Tree])],
    named[Option[Int]],
    named[Option[Option[Double]]],
    named[Option[_]],
    named[List[Nothing]],
    named[Any],
    named[AnyRef],
    named[Entity],
    named[Holder.Trait with Product],
    named[Tree with Holder.Trait],
    named[Option[_ <: Tree]],
    named[Box[_]],
    named[Vector[Box[Option[Int]]]],
    named[optimus.platform.cm.Knowable[Int]],
    named[scala.collection.immutable.Range],
    named[Int => String],
    named[`odd-class`],
    named[MSUnique],
    named[BusinessEvent],
    named[scala.collection.Seq[Int]],
    named[AliasOfList[AliasOfNested]],
    named[Meter],
    named[Option[Meter]],
    named[Array[Int]],
    named[Array[String]],
    named[Option[_ <: Option[Int]]],
    named[Map[String, _]],
    named[Option[List[_]]],
    named[ReferenceHolder[Person]],
    named[Compressed[String]],
    named[Knowable[Int]],
    named[Day.Value with Holder.Trait],
    named[Option[Tree with Holder.Trait]],
    named[Enumeration#Value],
    named[Mixed.Special],
    named[Layered],
    named[Ordered[String]],
    named[InlineEntity],
    named[Option[_ <: (Int, Holder.In)]],
    named[Embeddable],
    named[optimus.datatype.FullName[optimus.datatype.Classification.Client]],
    named[TimeUnit],
    named[java.lang.Boolean],
    named[ListMap[String, Int]],
    named[TreeMap[String, SortedSet[Int]]],
    named[Range],
    named[(Int, Int, Int, Int)],
    named[(Int, Int, Int, Int, Int)],
    named[(Int, Int, Int, Int, Int, Int)],
    named[(Int, Int, Int, Int, Int, Int, Int)],
    named[(Int, Int, Int, Int, Int, Int, Int, Int)],
    named[(Int, Int, Int, Int, Int, Int, Int, Int, Int)],
    named[(Int, Int, Int, Int, Int, Int, Int, Int, Int, String)]
  )
  private val types: Seq[Type] = named.map(_._1)

  private def same(what: String)(reflection: Type => Any)(descriptor: Type => Any): Unit =
    assertEquals(
      what,
      "",
      types
        .map(t => (t, reflection(t), descriptor(t)))
        .collect { case (t, r, d) if r != d => s"$t: reflection says $r, the descriptor $d" }
        .mkString("\n"))

  @Test def coversEveryField(): Unit = {
    val fields =
      typeOf[AllFields].decls.toSeq.filter(m => m.isMethod && m.asMethod.isGetter).map(_.typeSignature.finalResultType)
    assertEquals(55, fields.size)
    assertEquals(Nil, fields.filterNot(f => types.exists(_ =:= f)))
  }

  /** The two ways to make a descriptor agree, so it doesn't matter which one a process uses. */
  @Test def macros(): Unit = {
    val differences = named.collect {
      case (t, d) if d != TypeDesc.of(t) => s"$t: ${show(d)}, not ${show(TypeDesc.of(t))}"
    }
    assertEquals("", differences.mkString("\n"))
  }
  private def show(d: TypeDesc): String = s"(${d.cls}, ${d.name}, ${d.args.map(show)}, ${d.form})"

  /** Code that wants a reflection type gets the same one from a descriptor, except for unknown type arguments. */
  @Test def reflectionTypes(): Unit = {
    def isKnown(d: TypeDesc): Boolean = d.form != TypeDesc.Existential && d.args.forall(isKnown)
    val differences = named.collect { case (t, d) if isKnown(d) && !(d.tpe =:= t) => s"$t: ${d.tpe}" }
    assertEquals("", differences.mkString("\n"))
    assertEquals(typeOf[Option[Tree]].toString, TypeDescOf[Option[_ <: Tree]].tpe.toString)
  }

  /** A type parameter is filled in from a descriptor or a tag, whichever is in scope. */
  @Test def typeParameters(): Unit = {
    def withTag[T: TypeTag] = Seq(TypeDescOf[T], TypeDescOf[Map[String, T]], TypeDescOf[Array[T]])
    def withDesc[T: TypeDescOf] = Seq(TypeDescOf[T], TypeDescOf[Map[String, T]], TypeDescOf[Array[T]])
    val expected = Seq(TypeDescOf[Holder.In], TypeDescOf[Map[String, Holder.In]], TypeDescOf[Array[Holder.In]])
    assertEquals(expected, withTag[Holder.In])
    assertEquals(expected, withDesc[Holder.In])
  }

  @Test def picklers(): Unit = {
    def answer(pickler: => AnyRef): Any = Try(pickler).fold(_.getClass, identity)
    same("pickler")(t => answer(Registry.picklerOfType(t)))(t => answer(Registry.picklerOfDesc(descOf(t))))
    same("unpickler")(t => answer(Registry.unpicklerOfType(t)))(t => answer(Registry.unpicklerOfDesc(descOf(t))))
    def generic[T: TypeTag] = Registry.picklerOf[Option[T]]
    assertSame(Registry.picklerOf[Option[Int]], generic[Int])
    assertSame(Registry.picklerOf[Option[Int]], Registry.picklerOf(typeTag[Option[Int]]))
  }
  private def descOf(t: Type): TypeDesc = named.collectFirst { case (`t`, d) => d }.get

  /** Both kinds of custom pickling see the type arguments. */
  @Test def customPickling(): Unit = {
    assertEquals(Seq(classOf[Int]), Registry.picklerOf[ByDesc[Int]].asInstanceOf[Args[_]].args)
    assertEquals(Seq(classOf[Int]), Registry.unpicklerOf[ByDesc[Int]].asInstanceOf[Args[_]].args)
    assertEquals(Seq(classOf[Int]), Registry.picklerOf[ByType[Int]].asInstanceOf[Args[_]].args)
    assertEquals(Seq(classOf[Int]), Registry.unpicklerOf[ByType[Int]].asInstanceOf[Args[_]].args)
    assertEquals(Seq(classOf[Int]), Registry.picklerOfType(typeOf[ByDesc[Int]]).asInstanceOf[Args[_]].args)
  }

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

  /** The order decides which of two matching rules is used. At run time, interfaces that another implies are missing. */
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

  /** A key keeps the normal form and a field the custom one, whichever is asked for first. */
  @Test def customPicklingOfKeys(): Unit = {
    def written[T](t: T, pickler: Pickler[T]): Any = {
      val out = new PropertyMapOutputStream
      out.write(t, pickler)
      out.value
    }
    def key(pickled: Any): Unit = assertEquals(3, pickled.asInstanceOf[PickledProperties].get("i").get)

    key(written(KeyFirst(3), PicklingMacros.findPickler(KeyFirst(3))))
    assertEquals(6, written(KeyFirst(3), Registry.picklerOf[KeyFirst]))

    assertEquals(6, written(FieldFirst(3), Registry.picklerOf[FieldFirst]))
    key(written(FieldFirst(3), PicklingMacros.findPickler(FieldFirst(3))))
  }

  /** Asking by class gives the custom pickling too, whichever is asked for first, and leaves keys alone. */
  @Test def customPicklingByClass(): Unit = {
    assertSame(ClassFirstSpec, Registry.unsafePicklerOfClass(classOf[ClassFirst]))
    assertSame(ClassFirstSpec, Registry.picklerOf[ClassFirst])
    assertSame(ClassFirstSpec, Registry.unsafeUnpicklerOfClass(classOf[ClassFirst]))
    assertSame(ClassFirstSpec, Registry.unpicklerOf[ClassFirst])

    assertSame(TypeFirstSpec, Registry.picklerOf[TypeFirst])
    assertSame(TypeFirstSpec, Registry.unsafePicklerOfClass(classOf[TypeFirst]))
    assertSame(TypeFirstSpec, Registry.unpicklerOf[TypeFirst])
    assertSame(TypeFirstSpec, Registry.unsafeUnpicklerOfClass(classOf[TypeFirst]))

    assertNotSame(ClassFirstSpec, PicklingMacros.findPickler(ClassFirst(3)))
    assertNotSame(TypeFirstSpec, PicklingMacros.findPickler(TypeFirst(3)))
  }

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
