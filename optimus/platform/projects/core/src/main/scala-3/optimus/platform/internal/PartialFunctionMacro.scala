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
package optimus.platform.internal
import scala.language.`3.4`

import optimus.graph.Node
import optimus.platform.OptimusPartialFunction
import scala.quoted.*

/** Rebuilds a partial function literal as an OptimusPartialFunction, whose bodies the entity plugin can turn into nodes. */
object PartialFunctionMacro {
  inline def toOpf[T1, R](inline pf: PartialFunction[T1, R]): OptimusPartialFunction[T1, R] = ${ pfToOpf[T1, R]('pf) }

  // TODO: port findNaughtyExceptions, which rejects handlers for exceptions that recover may not catch
  def pfToOpf[T1: Type, R: Type](pf: Expr[PartialFunction[T1, R]])(using Quotes): Expr[OptimusPartialFunction[T1, R]] = {
    import quotes.reflect.*
    def casesOf(t: Term): List[CaseDef] = t match {
      case Inlined(_, Nil, u)                                             => casesOf(u)
      case Typed(u, _)                                                    => casesOf(u)
      case Block(Nil, u)                                                  => casesOf(u)
      case Block(List(DefDef(_, _, _, Some(Match(_, cs)))), Closure(_, _)) => cs
      case o => report.errorAndAbort("Expected a partial function literal", o.pos)
    }
    val cases = casesOf(pf.asTerm)
    def matching[A: Type](x: Expr[T1], cs: List[CaseDef], last: Expr[A])(using q: Quotes): Expr[A] = {
      val sel = '{ $x: @unchecked }.asTerm
      val default = CaseDef(Wildcard(), None, last.asTerm)
      Match(sel, (cs :+ default).map(_.changeOwner(Symbol.spliceOwner))).asExprOf[A]
    }
    '{
      new OptimusPartialFunction[T1, R] {
        final override def apply$_newNode(x: T1): Node[R] =
          optimus.core.CoreAPI.nodify[R](${ matching[R]('x, cases, '{ throw new MatchError(x) }) })
        final override protected def isDefinedAt$_newNode(x: T1): Node[Boolean] =
          optimus.core.CoreAPI.nodify[Boolean](${ matching[Boolean]('x, cases.map(c => CaseDef(c.pattern, c.guard, Literal(BooleanConstant(true)))), '{ false }) })
      }
    }
  }
}
