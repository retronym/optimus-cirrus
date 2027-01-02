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

private[utils] trait SourceCodeMacros {

  /** Sequester code in a Function0 in _1, and return its source as _2 */
  inline def codeString[X](inline x: X): (() => X, String) = ${ SourceCodeMacros.codeString[X]('x) }
  inline def codeBetweenComments(inline commentBefore: String, inline commentAfter: String): String =
    ${ SourceCodeMacros.codeBetweenComments('commentBefore, 'commentAfter) }
}

object SourceCodeMacros {
  /** The code and its source text, without the braces around it or its indentation. */
  def codeString[X: Type](x: Expr[X])(using Quotes): Expr[(() => X, String)] = {
    import quotes.reflect.*
    val source = x.asTerm.pos.sourceCode.fold(x.show) { text =>
      val lines = text.replaceFirst("""^[\s\n]*\{[\s\n]*\n""", "").replaceFirst("""[\s\n]*\}$""", "").split("\n")
      val indent = lines.map(_.replaceFirst("\\S.*", "").length).min
      lines.map(_.substring(indent)).mkString("\n")
    }
    '{ (() => $x, ${ Expr(source) }) }
  }

  def codeBetweenComments(before: Expr[String], after: Expr[String])(using Quotes): Expr[String] = {
    import quotes.reflect.*
    val lines = Position.ofMacroExpansion.sourceFile.content.getOrElse(report.errorAndAbort("no source")).split('\n').toIndexedSeq
    def line(comment: String) = lines.indexWhere(_.contains("// " + comment)) match {
      case -1 => report.errorAndAbort(s"Can't find $comment")
      case i  => i
    }
    val (i1, i2) = (line(before.valueOrAbort), line(after.valueOrAbort))
    if (i2 <= i1) report.errorAndAbort(s"No lines between ${before.valueOrAbort} and ${after.valueOrAbort}")
    Expr((i1 + 1 until i2).map(lines(_).replaceFirst("^\\s+", "")).mkString("\n"))
  }
}
