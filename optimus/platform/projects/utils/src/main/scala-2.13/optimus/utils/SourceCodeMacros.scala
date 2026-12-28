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

import scala.language.experimental.macros
import scala.reflect.macros.whitebox

private[utils] trait SourceCodeMacros {

  /** Sequester code in a Function0 in _1, and return its source as _2 */
  def codeString[X](x: X): (() => X, String) = macro SourceCodeMacros.codeString$impl[X]
  def codeBetweenComments(commentBefore: String, commentAfter: String): String = macro SourceCodeMacros.codeBetweenComments$impl
}

object SourceCodeMacros {
  def codeString$impl[X: c.WeakTypeTag](c: whitebox.Context)(x: c.Expr[X]): c.Expr[(() => X, String)] = {
    import c.universe._
    val xt = x.tree
    val pos = xt.pos
    val source =
      if (pos.isRange) {
        val lines = pos.source.content
          .slice(pos.start, pos.end)
          .mkString
          .replaceFirst("""^[\s\n]*\{[\s\n]*\n""", "")
          .replaceFirst("""[\s\n]*\}$""", "")
          .split("\n")
        val indent = lines.map(_.replaceFirst("\\S.*", "").length).min
        lines.map(_.substring(indent)).mkString("\n")
      } else
        xt.toString
    val s = Literal(Constant(source))
    val xtu = c.untypecheck(xt)
    val xtc = c.typecheck(q"""(() => {$xtu}, $s)""")
    c.Expr[(() => X, String)](xtc)
  }

  def codeBetweenComments$impl(
      c: whitebox.Context)(commentBefore: c.Expr[String], commentAfter: c.Expr[String]): c.Expr[String] = {
    import c.universe._
    val q"${c1: String}" = commentBefore.tree
    val q"${c2: String}" = commentAfter.tree
    val source = c.macroApplication.pos.source.content.mkString.split('\n').toIndexedSeq.zipWithIndex
    val i1 = source.find(_._1.contains("// " + c1)).getOrElse(throw new Exception(s"Can find $c1 in $source"))._2
    val i2 = source.find(_._1.contains("// " + c2)).getOrElse(throw new Exception(s"Can find $c2 in $source"))._2
    assert(i2 > i1, s"No lines between $c1 and $c2")
    val snippet = (i1 + 1 until i2).map(source(_)._1.replaceFirst("^\\s+", "")).mkString("\n")
    c.Expr[String](Literal(Constant(snippet)))
  }
}
