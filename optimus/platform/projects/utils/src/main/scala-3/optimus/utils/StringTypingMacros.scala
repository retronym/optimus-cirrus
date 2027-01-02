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
package optimus.utils

// The import lets quotes nest: the 3.0-migration rules for implicits report the nested Quotes as ambiguous.
import scala.language.`3.4`
import scala.quoted.*

private[utils] trait StringTypingMacros {
  /**
   * methodFrameName[Clazz]("method") will return "fully/qualified/Clazz.method"
   * Valid for ScalaClass#method, JavaClass#method and a static JavaClass.method.
   * For scala object methods, see objectMethodFrameName below.
   * Turn # into $ so inner classes match java .getClass
   */
  inline def methodFrameString[X](inline method: String): String = ${ StringTypingMacros.methodFrame[X]('method) }

  /**
   * objectMethodFrameName(MyObject, "method") will return "fully/qualified/MyObject$.method"
   */
  inline def objectMethodFrameString[X](obj: X, inline method: String): String =
    ${ StringTypingMacros.objectMethodFrame[X]('method) }
}

object StringTypingMacros {
  private def frame[X: Type](method: Expr[String], moduleSuffix: String)(using q: Quotes): Expr[String] = {
    import q.reflect.*
    val cls = TypeRepr.of[X].dealias.typeSymbol
    val name = method.valueOrAbort
    val static = cls.flags.is(Flags.JavaDefined) && cls.companionModule.methodMember(name).nonEmpty
    if (cls.methodMember(name).isEmpty && !static) report.errorAndAbort(s"Method $name not found in ${cls.fullName}")
    def binary(s: Symbol): String = {
      val simple = s.name.stripSuffix("$")
      if (s.owner.isPackageDef) s.owner.fullName.replace('.', '/') + "/" + simple else binary(s.owner) + "$" + simple
    }
    Expr(binary(cls) + moduleSuffix + "." + name)
  }
  def methodFrame[X: Type](method: Expr[String])(using Quotes): Expr[String] = frame[X](method, "")
  def objectMethodFrame[X: Type](method: Expr[String])(using Quotes): Expr[String] = frame[X](method, "$")
}
