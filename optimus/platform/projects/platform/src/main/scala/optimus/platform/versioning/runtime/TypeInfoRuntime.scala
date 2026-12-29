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
package optimus.platform.versioning.runtime

import optimus.platform._
import optimus.platform.annotations.internal.EntityMetaDataAnnotation
import optimus.platform.pickling.ClassDesc
import optimus.platform.pickling.MemberDesc
import optimus.platform.pickling.TypeDesc
import optimus.platform.storable.Entity
import optimus.platform.storable.EntityImpl
import optimus.platform.storable.InlineEntity
import optimus.platform.versioning.RegisteredFieldType
import optimus.platform.versioning.RegisteredFieldTypeOf
import optimus.platform.versioning.RegisteredFieldTypeT
import optimus.platform.versioning.RftShape
import optimus.platform.versioning.TypeInfoApiBase
import optimus.platform.versioning.VersioningUtilsBase

import java.lang.reflect.Modifier
import scala.collection.immutable.ListMap
import scala.collection.immutable.SortedMap
import optimus.reflect.{currentMirror => cm}
import optimus.reflect.{universe => ru}

object TypeInfoRuntime {
  // Lazy, because classes with a record don't need it
  lazy val runtime = new TypeInfoRuntime(cm)

  def shapeOf(clz: Class[_], matchEmbeddable: Boolean = false): RftShape =
    recordedShape(clz, matchEmbeddable).getOrElse(reflectedShape(clz, matchEmbeddable))

  private def recordedShape(cls: Class[_], matchEmbeddable: Boolean): Option[RftShape] =
    for {
      desc <- ClassDesc.of(cls)
      members <- desc.kind match {
        case ClassDesc.Embeddable => if (matchEmbeddable && isCaseClass(cls)) Some(desc.members) else None
        case _                    => storedMembers(cls)
      }
    } yield {
      val fields = members.map[(String, RegisteredFieldTypeT)](m => m.storedName -> fieldTypeOf(m.storedType))
      new RftShape(desc.tpe.name, SortedMap(fields: _*), isCanonical = true)
    }

  private def fieldTypeOf(tpe: TypeDesc) = RegisteredFieldTypeOf(tpe.instantiate(Nil))
  // Traits and objects are rejected
  private def isCaseClass(cls: Class[_]) = !Modifier.isAbstract(cls.getModifiers) && !cls.getName.endsWith("$")

  /**
   * What an entity or event stores, with what it inherits. None if it extends a stored class without a record, because
   * the members of that class would be missing.
   */
  private def storedMembers(cls: Class[_]): Option[List[MemberDesc]] = {
    val classes = TypeDesc(cls, cls.getName).superclasses
    if (classes.exists(c => isStored(c) && ClassDesc.of(c).isEmpty)) None
    else {
      val members = classes.flatMap(ClassDesc.of(_)).flatMap(_.members).filter(_.isStored)
      // A property that is declared more than once is taken from the first class
      Some(members.foldLeft(ListMap.empty[String, MemberDesc]) { (acc, m) =>
        if (acc.contains(m.storedName)) acc else acc.updated(m.storedName, m)
      }.values.toList)
    }
  }

  // The hand-written base classes store nothing themselves
  private val bases = Set[Class[_]](
    classOf[Entity],
    classOf[InlineEntity],
    classOf[EntityImpl],
    classOf[BusinessEvent],
    classOf[BusinessEventImpl])
  private def isStored(cls: Class[_]): Boolean = !bases(cls) && {
    val entity = cls.getDeclaredAnnotation(classOf[EntityMetaDataAnnotation])
    if (entity ne null) entity.isStorable else classOf[BusinessEvent].isAssignableFrom(cls)
  }

  private[optimus] def reflectedShape(clz: Class[_], matchEmbeddable: Boolean): RftShape = {
    val (tp, name) = getTypeAndSymbolName(clz)
    runtime.TypeInfo(tp, name, matchEmbeddable).shape
  }

  def getRegisteredFieldType(clz: Class[_], fieldName: String): RegisteredFieldType =
    ClassDesc
      .of(clz)
      .flatMap(_.members.find(_.name == fieldName))
      .fold(reflectedFieldType(clz, fieldName))(m => fieldTypeOf(m.tpe))

  private[optimus] def reflectedFieldType(clz: Class[_], fieldName: String): RegisteredFieldType = {
    val tp = getType(clz)
    val memberSymbol = tp.decl(ru.TermName(fieldName))
    runtime.getType(memberSymbol)
  }

  private def getTypeAndSymbolName(clz: Class[_]) = {
    val classSymbol = cm.classSymbol(clz)
    (classSymbol.selfType, classSymbol.fullName)
  }

  private def getType(clz: Class[_]) = {
    val classSymbol = cm.classSymbol(clz)
    classSymbol.selfType
  }
}

class TypeInfoRuntime(val mirror: ru.Mirror) extends VersioningUtilsBase with TypeInfoApiBase {
  type U = ru.type
  override val u: U = ru

  override protected def registeredFieldTypeOf(t: u.Type): RegisteredFieldType =
    RegisteredFieldTypeOf(TypeDesc.of(t.getUnderlying.asInstanceOf[ru.Type]))

  def getType(symbol: ru.Symbol) = symbol.typeSignature.asInstanceOf[u.Type].fieldType

  object TypeInfo {
    val invalidTypesMsg = "Valid types are concrete entity/event/embeddable case classes."
    val invalidTypeMsg = "Valid types are concrete entity/event types."

    def apply(tp: ru.Type, className: String, matchEmbeddable: Boolean = false): TypeInfo = {
      val tpe = tp.asInstanceOf[u.Type]
      createTypeInfo(tpe, className, matchEmbeddable)
    }

    def createTypeInfo(tpe: u.Type, className: String, matchEmbeddable: Boolean): TypeInfo = {
      tpe.dealias match {
        case t: u.TypeRefApi if t <:< types.entityCompanionBase =>
          EntityCompanionTypeInfo(t, t.companion, className)
        case t: u.TypeRefApi if t <:< types.entity =>
          EntityCompanionTypeInfo(t.companion.asInstanceOf[u.TypeRef], t, className)

        case t: u.TypeRefApi if t <:< types.eventCompanionBase => EventCompanionTypeInfo(t, t.companion, className)
        case t: u.TypeRefApi if t <:< types.businessEvent =>
          EventCompanionTypeInfo(t.companion.asInstanceOf[u.TypeRef], t, className)

        case t: u.TypeRefApi if matchEmbeddable && t.sym.companion.hasAnnotation[embeddable] =>
          EmbeddableCompanionTypeInfo(t, t.companion, className)
        case t: u.TypeRefApi
            if matchEmbeddable && t.sym.isClass && !t.sym.isAbstract && t.sym.hasAnnotation[embeddable] =>
          EmbeddableCompanionTypeInfo(t.companion.asInstanceOf[u.TypeRef], t, className)

        case e: u.ExistentialTypeApi => createTypeInfo(e.underlying, className, matchEmbeddable)
        case _ =>
          val msg =
            if (matchEmbeddable)
              s"Type $className is not valid. $invalidTypesMsg"
            else s"Type $className is not valid. $invalidTypeMsg"
          throw new IllegalArgumentException(msg)
      }
    }
  }

  protected abstract class TypeInfo(t: u.Type) extends CompanionTypeInfoBase(t) {
    val className: String

    final lazy val shape: RftShape = {
      val storedProps: Seq[(String, RegisteredFieldTypeT)] = allStoredProperties.iterator.map { case (name, meta) =>
        (name, meta.rft)
      }.toIndexedSeq
      new RftShape(className, SortedMap(storedProps: _*), isCanonical)
    }
  }

  abstract class EmbeddableTypeInfo(moduleType: u.TypeRef) extends TypeInfo(moduleType) with EmbeddableTypeInfoApi {
    // To support generic type
    override def getFieldType(field: String): Option[u.Type] =
      super.getFieldType(field).map(_.asSeenFrom(classType, classType.typeSymbol))
  }

  case class EntityCompanionTypeInfo(
      moduleType: u.TypeRef,
      override protected val classType: u.Type,
      override val className: String)
      extends TypeInfo(moduleType)
      with EntityTypeInfoApi

  case class EventCompanionTypeInfo(
      moduleType: u.TypeRef,
      override protected val classType: u.Type,
      override val className: String)
      extends TypeInfo(moduleType)
      with BusinessEventTypeInfoApi

  case class EmbeddableCompanionTypeInfo(
      moduleType: u.TypeRef,
      override protected val classType: u.Type,
      override val className: String)
      extends EmbeddableTypeInfo(moduleType)
}
