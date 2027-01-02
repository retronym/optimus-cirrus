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

import scala.language.`3.4`
import scala.quoted.*

object MacroUtils {
  final case class SourceLocation(column: Int, line: Int, method: String, className: String, sourceName: String) {
    override def toString: String = s"($className:$line)"
    def details: String = s"$method ($className:$line)"
    def stackTraceString = s"$className.$method($sourceName:$line)"
    def asStackTraceElement = new StackTraceElement(className, method, sourceName, line)
    def clickableSource: String = {
      val prefix = if (method.contains(".")) method else s"$className.$method"
      s"$prefix(${sourceName.drop(sourceName.lastIndexOf("/") + 1)}:$line)"
    }
  }
  object SourceLocation {
    implicit inline def makeSourceLocation: SourceLocation = ${ impl }
    def impl(using Quotes): Expr[SourceLocation] = {
      import quotes.reflect.*
      val p = Position.ofMacroExpansion
      def enc(s: Symbol)(f: Symbol => Boolean): Symbol = if (s.isNoSymbol || f(s)) s else enc(s.owner)(f)
      val cls = enc(Symbol.spliceOwner)(_.isClassDef)
      val m = enc(Symbol.spliceOwner)(s => s.isDefDef && !s.flags.is(Flags.Synthetic) && !s.flags.is(Flags.Macro))
      '{ SourceLocation(${ Expr(p.startColumn + 1) }, ${ Expr(p.startLine + 1) }, ${ Expr((if (m.isNoSymbol) cls else m).fullName) },
          ${ Expr(cls.fullName) }, ${ Expr(p.sourceFile.name) }) }
    }
    val Unknown = SourceLocation(-1, -1, "Unknown", "Unknown", "Unknown")
  }
}
