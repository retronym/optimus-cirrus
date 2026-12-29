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

import optimus.core.utils.RuntimeMirror
import optimus.platform.util.ReflectUtils

import java.lang.invoke.MethodHandle
import java.lang.invoke.MethodHandles
import optimus.reflect.universe._

/**
 * Unfortunately, the Scala Reflection API is not thread safe, so we need to ensure we lock before accessing it. This
 * object contains all the scala reflection logic for the generation of (un)picklers at runtime
 */
private[pickling] object PicklingReflectionUtils {

  private val cls = getClass
  // Lazy, because unpickling an enumeration uses this object but needs no reflection
  private lazy val mirror = RuntimeMirror.forClass(cls)

  def classToType(clazz: Class[_]): Type = mirror.classSymbol(clazz).toType

  def extractName(tpe: Type): String = {
    // Scala enums require to consider the name of the object, rather than the class itself.
    // This avoid all the enums to have a correct extracted name rather than "class Value"
    val extractedType = if (isScalaEnum(tpe)) getOwnerCompanion(tpe) else tpe
    extractName(typeSymbol(extractedType))
  }

  def extractName(symbol: Symbol): String = {
    info(symbol) match {
      case rt: RefinedType => parents(rt).map(extractName).mkString(" with ")
      case _               =>
        // Using fullName as key to avoid bug related to de-aliasing such as https://github.com/scala/bug/issues/6474
        fullName(symbol)
    }
  }

  def companionObjectInstance(tpe: Type): Any = {
    val tpeName = tpe.typeSymbol.fullName
    // [SEE_INNER_EMBEDDABLE_TRAIT] avoid recursive update during initialisation triggered by RuntimeMirror.forClass
    // (in fallback case)
    RuntimeMirror.moduleByName(tpeName, cls, cached = false)
  }

  private def getOwnerCompanion(tpe: Type): Type = tpe match {
    case RefinedType(parent :: _, _) => getOwnerCompanion(parent)
    case _                           => getUnderlyingType(tpe.asInstanceOf[TypeRef].pre)
  }

  def getUnpickleConverterMethodHandle(clz: Class[_]): Option[MethodHandle] = {
    clz.getDeclaredMethods
      .find(_.isAnnotationPresent(classOf[unpickleConverter]))
      .map { m =>
        if (m.getParameterCount == 1 && m.getParameterTypes()(0) == classOf[String])
          MethodHandles.lookup().unreflect(m)
        else
          throw new PicklingException(
            s"Method ${m.getName} does not satisfy the constraints of " +
              s"${classOf[unpickleConverter].getName}. It needs to be a method with a single String argument")
      }
  }

  def getUnderlyingType(tpe: Type): Type = ReflectUtils.underlyingType(tpe)

  def getTypeArgs(tpe: Type): List[Type] = tpe.dealias.typeArgs

  def extractCtorArgs(tpe: Type): List[(String, Type)] = {
    tpe.typeSymbol.asClass.primaryConstructor.asMethod.infoIn(tpe).paramLists.head.map { symbol =>
      val symbolName = symbol.name.decodedName.toString
      val symbolType = symbol.info.typeSymbol.info match {
        case bounds: TypeBounds => bounds.hi
        case _                  => symbol.typeSignature
      }
      symbolName -> symbolType
    }
  }

  def manifestOf[T](tp: Type): Manifest[T] = TypeDesc.of(tp).manifest.asInstanceOf[Manifest[T]]

  private lazy val enumerationTpe = typeOf[Enumeration#Value]
  def isScalaEnum(tpe: Type): Boolean = tpe <:< enumerationTpe

  def getEncodedName(tpe: Type): String =
    tpe.typeSymbol.asClass.name.encodedName.toString

  def tpeDeepDealias(tpe: Type): Type = tpe.map(t => t.dealias)

  private def info(symbol: Symbol): Type = symbol.info

  private def typeSymbol(tpe: Type): Symbol = tpe.typeSymbol

  private def parents(rt: RefinedType): List[Type] = rt.parents

  private def fullName(symbol: Symbol): String = symbol.fullName

  private def typeSignature(module: ModuleSymbol): Type = module.typeSignature

  def safeAppliedType[T](weakTypeTag: WeakTypeTag[T], args: List[Type]): Type = appliedType(weakTypeTag.tpe, args)
}
