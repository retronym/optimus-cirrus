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
package optimus.platform.relational.tree

import scala.language.`3.4`

import scala.quoted.*

private[tree] trait MethodPositionMacros {
  implicit inline def position: MethodPosition = ${ MethodPositionMacros.impl }
}

object MethodPositionMacros {
  def impl(using q: Quotes): Expr[MethodPosition] = {
    import q.reflect.*
    val p = Position.ofMacroExpansion
    val path = p.sourceFile.path.replace("\\", "/").split("src/").last
    '{ new MethodPosition(${ Expr(s"source-$path,line-${p.startLine + 1},offset=${p.start},column=${p.startColumn + 1}") }) }
  }
}
