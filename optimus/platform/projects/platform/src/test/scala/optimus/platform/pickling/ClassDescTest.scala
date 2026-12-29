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
import optimus.platform.annotations.internal.ClassRecord
import optimus.platform.annotations.internal._projected
import optimus.platform.names.GoldenNames
import optimus.platform.names.corpus._
import optimus.platform.storable._
import optimus.platform.util.dalschema.ClassInfo
import optimus.platform.versioning.RftShape
import optimus.platform.versioning.runtime.TypeInfoRuntime
import optimus.reflect.currentMirror
import optimus.reflect.universe.{Tree => _, _}
import org.junit.Assert.assertEquals
import org.junit.Test

import scala.util.Try

@event trait Dated { val on: java.time.LocalDate }
@event class Traded(val id: Int, val deal: ClassDescTest.Deal, val on: java.time.LocalDate) extends Dated

object ClassDescTest {
  trait Untouched
  class Meters(val value: Double) extends AnyVal

  @stored @entity trait Priced { val price: Double; val currency: String = "USD" }
  @stored(projected = true) @entity class Deal(
      val id: Int,
      @indexed val desk: String,
      @indexed(unique = true, queryable = false) val ref: String,
      @projected val book: String,
      val price: Double,
      val counterparty: Person,
      hidden: Int,
      val parts: Map[String, Seq[Option[Holder.In]]]
  ) extends Priced {
    @key def deskAndBook: (String, String) = (desk, book)
    @indexed def byCurrency: String = currency
    @indexed @projected def upper: String = book
    @node def total: Double = price + hidden
    def label: String = desk
    val derived: String = desk
    val inferred = List(1)
    @node(tweak = true) def rate: Double = 1.0
    @backed @node(tweak = true) def spread: Double = 1.0
    private val internal: Int = 2
    def sum: Int = internal
  }
  @stored @entity class Keyed(@key val id: Int, val n: Int)
  @stored @entity trait Held[T] { val held: T; val many: Seq[T] }
  @stored @entity class HeldInt(val held: Int, val many: Seq[Int]) extends Held[Int]
  @stored @entity class HeldBy[A, B](val held: B, val many: Seq[B], val other: A) extends Held[B]
  @stored @entity trait Listed[T] { val items: Seq[T] = Nil; @backed @node(tweak = true) def first: Option[T] = None }
  @stored @entity trait ListedMore[A] extends Listed[Option[A]]
  @stored @entity class Strings(val id: Int) extends ListedMore[String]
  @stored @entity class Special(val name: String, val extra: Int) extends HasName with Untouched

  @entity class NeverStored(val n: Int)

  @embeddable final case class Pair[A, B <: Comparable[B]](first: A, second: Seq[B], both: Map[A, Option[B]])
  @embeddable sealed trait Shape[T]
  @embeddable final case class Square[T](side: T) extends Shape[T]
  @embeddable final case class Round(radius: Double)(val note: String, hidden: Int) extends Shape[Int]
  @embeddable(projected = true) final case class Awkward(
      wildcard: Option[_],
      bounded: Option[_ <: Tree],
      any: Any,
      compound: Tree with Untouched,
      wrapped: Meters,
      nested: Array[Array[Int]],
      `odd name`: Int,
      function: Int => String,
      nothing: List[Nothing]
  )

  private val classes: List[Class[_]] = List(
    classOf[AllFields],
    classOf[Person],
    classOf[HasName],
    classOf[Priced],
    classOf[Deal],
    classOf[Keyed],
    classOf[Held[_]],
    classOf[HeldInt],
    classOf[HeldBy[_, _]],
    classOf[Listed[_]],
    classOf[ListedMore[_]],
    classOf[Strings],
    classOf[Special],
    classOf[Traded],
    classOf[Dated],
    classOf[TopLevel],
    classOf[Box[_]],
    classOf[Fields],
    classOf[Holder.In],
    Holder.Leaf.getClass,
    classOf[Holder.Deep.Deeper],
    classOf[Tree],
    classOf[Tree.Node],
    classOf[Tree.Labelled[_]],
    Tree.Empty.getClass,
    classOf[SubTree],
    OutsideObject.getClass,
    classOf[`Odd-Leaf`],
    classOf[Pair[_, _]],
    classOf[Shape[_]],
    classOf[Square[_]],
    classOf[Round],
    classOf[Awkward]
  )
}

/** The record that the entity plugin adds has to say what reflection finds, and has to be the same on both compilers. */
class ClassDescTest {
  import ClassDescTest._

  private def record(cls: Class[_]): ClassDesc =
    ClassDesc.of(cls).getOrElse(throw new AssertionError(s"$cls has no record"))

  /** The members of a class and of all that it extends. A property that is declared twice is taken from the first. */
  private def members(cls: Class[_]): List[MemberDesc] =
    TypeDesc(cls, "").superclasses
      .flatMap(ClassDesc.of(_))
      .flatMap(_.members)
      .foldLeft(List.empty[MemberDesc])((acc, m) => if (acc.exists(_.name == m.name)) acc else m :: acc)

  private def symbol(cls: Class[_]) = currentMirror.classSymbol(cls)

  @Test def sameTextOnBothCompilers(): Unit =
    GoldenNames.check(
      "class-records.txt",
      for {
        cls <- classes
        text = cls.getDeclaredAnnotation(classOf[ClassRecord]).value
        (line, i) <- text.toList.zipWithIndex
      } yield s"${cls.getName}.$i" -> line
    )

  @Test def typesOfMembers(): Unit = {
    val different = for {
      cls <- classes
      m <- record(cls).members
      declared = symbol(cls).toType.decl(TermName(m.name).encodedName)
      expected = TypeDesc.of(declared.typeSignature.finalResultType)
      actual = m.tpe.instantiate(Nil)
      if actual != expected
    } yield s"${cls.getName}.${m.name}: $expected, recorded as $actual"
    assertEquals("", different.mkString("\n"))
  }

  @Test def shapes(): Unit = classes.foreach { cls =>
    def show(shape: => RftShape) = Try(shape).map(s => (s.className, s.fields.toList, s.isCanonical)).toOption
    for (matchEmbeddable <- List(true, false)) {
      val expected = show(TypeInfoRuntime.reflectedShape(cls, matchEmbeddable))
      assertEquals(cls.getName, expected, show(TypeInfoRuntime.shapeOf(cls, matchEmbeddable)))
    }
  }

  @Test def fieldTypes(): Unit =
    for (cls <- classes; name <- record(cls).members.map(_.name) if TermName(name).encodedName.toString == name) {
      val expected = TypeInfoRuntime.reflectedFieldType(cls, name)
      assertEquals(s"${cls.getName}.$name", expected, TypeInfoRuntime.getRegisteredFieldType(cls, name))
    }

  /** Picklers are looked up by the types that the property infos have, which is what the companion declares. */
  @Test def properties(): Unit = {
    val infos = List(AllFields.info, Person.info, Deal.info, Keyed.info, Priced.info, HeldInt.info, HeldBy.info, Strings.info, Special.info)
    val stored = infos.flatMap(_.properties).filter(_.isStored)
    val different = stored.collect {
      case p if p.storedType != TypeDesc.of(p.typeTag.tpe) =>
        s"${p.entityInfo.runtimeClass.getName}.${p.name}: ${p.typeTag.tpe}, recorded as ${p.storedType}"
    }
    assertEquals("", different.mkString("\n"))
    assertEquals(Nil, stored.filter(p => ClassDesc.storedType(p.entityInfo.runtimeClass, p.name).isEmpty).map(_.name))
    // Inherited, with the type argument from two parents up
    val option = TypeDesc.of(typeOf[Option[String]])
    assertEquals(Some(TypeDesc.of(typeOf[Seq[Option[String]]])), ClassDesc.storedType(classOf[Strings], "items"))
    assertEquals(
      Some(TypeDesc(classOf[Option[_]], "scala.Option", TypeDesc(classOf[Option[_]], "scala.Option", option :: Nil) :: Nil)),
      ClassDesc.storedType(classOf[Strings], "backed$first"))
  }

  @Test def describedByClass(): Unit = {
    val others = List[Class[_]](
      classOf[Int],
      classOf[Unit],
      classOf[Object],
      classOf[String],
      classOf[java.lang.Integer],
      classOf[java.time.LocalDate],
      classOf[java.util.concurrent.TimeUnit],
      classOf[java.util.List[_]],
      classOf[BigDecimal],
      classOf[Option[_]],
      classOf[Meters],
      classOf[NeverStored],
      Singleton.getClass
    )
    (classes ::: others).foreach { cls =>
      assertEquals(TypeDesc.of(PicklingReflectionUtils.classToType(cls)), TypeDesc.ofClass(cls))
    }
  }

  @Test def schema(): Unit =
    classes.filter(c => record(c).kind == ClassDesc.Entity && !c.isInterface).foreach { cls =>
      val info = ClassInfo.fromName(symbol(cls).fullName)
      val expected = info.fields()
      assertEquals((symbol(cls).fullName, cls == classOf[Deal]), (info.className, info.isProjected))
      val actual = members(cls)
      // The schema has the val that stores a tweaked value of a @backed def, not the def
      assertEquals(cls.getName, expected.map(_.name).toSet, actual.map(_.storedName).toSet)
      def annotated(name: String) = actual.filter(_.annotations.exists(_.name == name))
      assertEquals(expected.filter(_.isKey).map(_.name).toSet, actual.filter(_.isKey).map(_.name).toSet)
      assertEquals(
        expected.filter(_.isIndexed).map(_.name).toSet,
        annotated("optimus.platform.indexed").map(_.name).toSet)
      assertEquals(
        expected.filter(_.isProjected).map(_.name).toSet,
        annotated(classOf[_projected].getName).map(_.name).toSet)
    }

  @Test def annotationArguments(): Unit = {
    val ref = record(classOf[Deal]).members.find(_.name == "ref").get.annotations.head
    assertEquals(Map("unique" -> true, "queryable" -> false), ref.args)
    assertEquals(false, ref.value("queryByEref", classOf[indexed]))
    assertEquals(Some(true), record(classOf[Deal]).annotations.find(_.name == "optimus.platform.stored").map(_.args("projected")))
  }

  /** A parameter in the type of a member is replaced by the argument, as reflection does for a type such as Box[Int]. */
  @Test def genericMembers(): Unit = {
    def check(tpe: Type): Unit = {
      val args = TypeDesc.of(tpe).args
      val expected = PicklingReflectionUtils.extractCtorArgs(tpe).map { case (n, t) => n -> TypeDesc.of(t) }
      val cls = currentMirror.runtimeClass(tpe)
      assertEquals(expected, record(cls).members.map(m => m.name -> m.tpe.instantiate(args)))
    }
    check(typeOf[Box[Int]])
    check(typeOf[Box[Box[Holder.In]]])
    check(typeOf[Pair[Int, String]])
    check(typeOf[Square[Option[Tree]]])
    assertEquals(List(TypeDesc.of(typeOf[Shape[Int]])), record(classOf[Round]).parents)
  }

  @Test def onlyStoredClassesHaveRecords(): Unit = {
    assertEquals(None, ClassDesc.of(classOf[NeverStored]))
    assertEquals(None, ClassDesc.of(Singleton.getClass))
    assertEquals(Nil, record(Holder.Leaf.getClass).members)
    assertEquals(List(classOf[HasName]), record(classOf[Special]).parents.map(_.cls))
  }
}
