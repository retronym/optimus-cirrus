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
package optimus.platform.util

import java.lang.{Boolean => JavaBoolean}
import java.lang.{Double => JavaDouble}
import java.lang.{Short => JavaShort}
import java.lang.{Integer => JavaInteger}
import java.lang.{Long => JavaLong}
import java.lang.{Float => JavaFloat}
import java.lang.{Character => JavaCharacter}
import java.lang.{Byte => JavaByte}
import optimus.platform.relational.tree.TypeInfo

object ScalaCompilerUtils extends RuntimeCompilation {
  private val primitiveMapping = Map[Class[_], String](
    JavaBoolean.TYPE -> "Boolean",
    JavaCharacter.TYPE -> "Char",
    JavaByte.TYPE -> "Byte",
    JavaShort.TYPE -> "Short",
    JavaInteger.TYPE -> "Int",
    JavaLong.TYPE -> "Long",
    JavaFloat.TYPE -> "Float",
    JavaDouble.TYPE -> "Double",
    classOf[Object] -> "Any"
  ) // Any gets compiled down to Object in the class definitions, so we need to convert back to this wider type

  def isPrimitive(clazz: Class[_]) = primitiveMapping.contains(clazz)

  // Returns true if any right type visible constructor arguments mask left type val/defs.
  def rightMasksLeft(right: TypeInfo[_], left: TypeInfo[_]): (Boolean, Seq[String]) = {
    right.concreteClass
      .map(concreteClass => {

        // Get constructor args
        val constructorArgs = right.primaryConstructorParams.map(_._1)

        // Get map of method name -> parameter list
        val baseMethodArgListMap =
          concreteClass.getMethods.map(method => (method.getName, method.getParameterTypes.toList)).toMap

        // Visible constructor arguments have a zero arg method
        val visibleConstructorArguments = constructorArgs.filter(arg =>
          baseMethodArgListMap.get(arg).map {
            case Nil => true
            case _   => false
          } getOrElse (false))

        // Get map of method name -> parameter list for all extension classes.
        val extensionMethodArgListMap = left.classes
          .flatMap(extensionClass =>
            extensionClass.getMethods.map(method => (method.getName, method.getParameterTypes.toList)))
          .toMap ++ left.pureStructuralMethods.map(signature => (signature.getName, Nil)).toMap

        // Do any base type visible constructor arguments mask extension methods?
        val masked = visibleConstructorArguments.filter(arg =>
          extensionMethodArgListMap.get(arg).map {
            case Nil => true
            case _   => false
          } getOrElse (false))

        (!masked.isEmpty, masked)
      })
      .getOrElse((false, Nil))
  }
}
