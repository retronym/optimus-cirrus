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
import java.time.Instant
import optimus.platform.*
import optimus.platform.pickling.PickledProperties
import optimus.platform.storable.Entity
import optimus.platform.storable.Storable
import optimus.platform.util.CopyHelper
import optimus.tools.scalacplugins.entity.reporter.CopyMethodAlarms.*

import scala.quoted.*

object CopyMethodMacros {
  private def copy[E <: Storable: Type](e: Expr[E], args: Expr[Seq[(Any, Any)]], event: Boolean, method: String)(using Quotes): Expr[E] = {
    import quotes.reflect.*
    val tpe = TypeRepr.of[E].widen
    val cls = tpe.typeSymbol
    def has(s: Symbol, name: String) = s.annotations.exists(_.tpe.typeSymbol.fullName == name)
    if (!event && !has(cls, "optimus.platform.stored")) OptimusReporter.alarm(TRANSIENT_ENTITY(method))
    val ctor = cls.primaryConstructor
    if (!cls.flags.is(Flags.Trait) && ctor.exists && ctor.flags.is(Flags.Private)) OptimusReporter.alarm(NO_PUBLIC_CTOR())

    def check(name: String, v: Term): Unit = {
      val field = cls.fieldMember(name)
      val s = if (field.exists) field else cls.methodMember(name).headOption.getOrElse(Symbol.noSymbol)
      if (!s.exists) OptimusReporter.alarm(NO_SUCH_PROPERTY(name, cls.fullName))
      else {
        if (s.flags.is(Flags.Private) || s.flags.is(Flags.Protected) || s.privateWithin.nonEmpty)
          OptimusReporter.alarm(NOT_PUBLIC_PROPERTY(name))
        // The property of an abstract type may be implemented by a val.
        if (!cls.flags.is(Flags.Abstract) && !cls.flags.is(Flags.Trait)) {
          if (!s.isValDef) OptimusReporter.alarm(NOT_VAL_PROPERTY(name))
          else if (has(s, "scala.transient") && !(event && name == "validTime")) OptimusReporter.alarm(NOT_STORABLE_PROPERTY(name))
          val param = ctor.paramSymss.flatten.find(p => p.isTerm && p.name == name)
          if ((s :: param.toList).exists(has(_, "optimus.platform.copyAsIs"))) OptimusReporter.alarm(COPY_ASIS_PROPERTY(name))
        }
        val expected = tpe.memberType(s).widenByName.widen
        val List(from, to) = List(v.tpe, expected).map(t => List("Byte", "Short", "Int", "Long", "Float", "Double").indexOf(t.widen.typeSymbol.fullName.stripPrefix("scala.")))
        if (!(v.tpe <:< expected || 0 <= from && from <= to)) OptimusReporter.alarm(TYPE_MISMATCH(expected.show, v.tpe.widen.show))
      }
    }
    val properties = args match {
      case Varargs(as) =>
        as.map {
          case '{ ($k: String, $v: b) } =>
            val name = k.valueOrAbort
            check(name, v.asTerm)
            '{ ($k: String, $v: Any) }
          case a => report.errorAndAbort(s"unexpected argument ${a.show}", a)
        }
      case _ => OptimusReporter.abort(NEED_NAMED_PARAM(method))
    }
    val all = Varargs(properties)
    '{ CopyHelper.copyHelp[E]($e)(PickledProperties($all*)) }
  }

  private def onlyNamed(args: Expr[Seq[Any]], method: String)(using Quotes): Unit = args match {
    case Varargs(Seq()) =>
    case _           => OptimusReporter.abort(NEED_NAMED_PARAM(method))
  }

  def dalModifyImpl[E <: Entity: Type](e: Expr[E], args: Expr[Seq[(Any, Any)]])(using Quotes): Expr[Unit] = {
    args match { case Varargs(Seq()) => OptimusReporter.alarm(NEED_SECOND_ARG_LIST()); case _ => }
    val copied = copy[E](e, args, event = false, "DAL.modify")
    '{ DAL.replace($e, $copied) }
  }
  def dalModify0Impl[E <: Entity: Type](e: Expr[E], args: Expr[Seq[Any]])(using Quotes): Expr[Unit] = {
    onlyNamed(args, "dalModify"); dalModifyImpl(e, '{ Seq.empty[(Any, Any)] })
  }
  def copyUniqueImpl[E <: Storable: Type](e: Expr[E], args: Expr[Seq[(Any, Any)]], event: Expr[Boolean])(using Quotes): Expr[E] =
    copy[E](e, args, event.valueOrAbort, "copyUnique")
  def copyUnique0Impl[E <: Storable: Type](e: Expr[E], args: Expr[Seq[Any]], event: Expr[Boolean])(using Quotes): Expr[E] = {
    onlyNamed(args, "copyUnique"); copy[E](e, Varargs(Nil), event.valueOrAbort, "copyUnique")
  }
}
