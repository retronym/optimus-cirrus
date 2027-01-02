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

import optimus.exceptions.ExceptionProxy
import optimus.exceptions.RTExceptionInterface
import optimus.exceptions.RTExceptionTrait
import optimus.exceptions.RTListStatic
import optimus.graph.Node
import optimus.platform.OptimusPartialFunction
import optimus.tools.scalacplugins.entity.reporter.PartialFunctionAlarms

import scala.quoted.*

/** Rebuilds a partial function literal as an OptimusPartialFunction, whose bodies the entity plugin can turn into nodes. */
object PartialFunctionMacro {
  inline def toOpf[T1, R](inline pf: PartialFunction[T1, R]): OptimusPartialFunction[T1, R] = ${ pfToOpf[T1, R]('pf) }

  /** The same for a handler of exceptions, which may only name those that fail the same way every time. */
  inline def toRecovery[R](inline pf: PartialFunction[Throwable, R]): OptimusPartialFunction[Throwable, R] = ${
    recoveryToOpf[R]('pf)
  }

  def recoveryToOpf[R: Type](pf: Expr[PartialFunction[Throwable, R]])(using
      Quotes): Expr[OptimusPartialFunction[Throwable, R]] = {
    checkExceptions(pf)
    pfToOpf[Throwable, R](pf)
  }

  private def casesOf(using q: Quotes)(t: q.reflect.Term): List[q.reflect.CaseDef] = {
    import q.reflect.*
    t match {
      case Inlined(_, Nil, u)                                             => casesOf(u)
      case Typed(u, _)                                                    => casesOf(u)
      case Block(Nil, u)                                                  => casesOf(u)
      case Block(List(DefDef(_, _, _, Some(Match(_, cs)))), Closure(_, _)) => cs
      case o => OptimusReporter.abortAt(PartialFunctionAlarms.NON_PARTIAL_FUNCTION(o.show), o.pos)
    }
  }

  // Unearth exceptions that we don't think can be caught in a referentially transparent manner.
  private def checkExceptions(pf: Expr[PartialFunction[Throwable, Any]])(using Quotes): Unit = {
    import quotes.reflect.*
    val rtException = Symbol.requiredModule("optimus.exceptions.RTException")
    def isRt(tpe: TypeRepr) = tpe <:< TypeRepr.of[RTExceptionTrait] || tpe <:< TypeRepr.of[RTExceptionInterface]
    // Scala 2 also accepts classes from -Xmacro-settings:rtException. Scala 3 offers macro settings to experimental code only.
    def isListed(tpe: TypeRepr) = RTListStatic.members.contains(tpe.dealias.typeSymbol.fullName)
    def checkType(tpe: TypeRepr, pos: Position, typePos: Position): Unit =
      if (tpe =:= TypeRepr.of[RTExceptionTrait] || tpe =:= TypeRepr.of[RTExceptionInterface])
        OptimusReporter.alarmAt(PartialFunctionAlarms.BROAD_EXCEPTION(), pos)
      else if (!isRt(tpe) && !isListed(tpe))
        OptimusReporter.abortAt(PartialFunctionAlarms.BAD_EXCEPTION(tpe.show), typePos)
    def check(pat: Tree, inRTException: Boolean): Unit = {
      def unspecified(pos: Position) =
        if (!inRTException) OptimusReporter.abortAt(PartialFunctionAlarms.UNSPECIFIED_EXCEPTION(), pos)
      pat match {
        case Bind(_, p)         => check(p, inRTException)
        case Alternatives(ps)   => ps.foreach(check(_, inRTException))
        case TypedOrTest(p, tpt) =>
          p match {
            case _: Unapply => check(p, inRTException)
            case _          => checkType(tpt.tpe, pat.pos, tpt.pos)
          }
        case Unapply(fun, _, args) =>
          val extractor = fun.symbol.owner
          if (extractor == rtException.moduleClass) args.foreach(check(_, inRTException = true))
          else if (fun.symbol.flags.is(Flags.Synthetic) && extractor.companionClass.flags.is(Flags.Case)) {
            // Scala 2 doesn't call unapply here, so it only looks at the class.
            if (!(extractor.companionClass.typeRef <:< TypeRepr.of[RTExceptionTrait]))
              OptimusReporter.abortAt(PartialFunctionAlarms.ERROR_TRANSFORM(pat.show), pat.pos)
          } else if (inRTException) OptimusReporter.alarmAt(PartialFunctionAlarms.NESTED_UNAPPLY(), pat.pos)
          else args.foreach(check(_, inRTException))
        case Wildcard() => unspecified(pat.pos)
        case t: Term if t.tpe <:< TypeRepr.of[RTExceptionTrait] =>
        case _: Ident | _: Select => unspecified(pat.pos)
        case _ => OptimusReporter.abortAt(PartialFunctionAlarms.ERROR_TRANSFORM(pat.show), pat.pos)
      }
    }
    casesOf(pf.asTerm).foreach(c => check(c.pattern, inRTException = false))
  }

  def pfToOpf[T1: Type, R: Type](pf: Expr[PartialFunction[T1, R]])(using Quotes): Expr[OptimusPartialFunction[T1, R]] = {
    import quotes.reflect.*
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
