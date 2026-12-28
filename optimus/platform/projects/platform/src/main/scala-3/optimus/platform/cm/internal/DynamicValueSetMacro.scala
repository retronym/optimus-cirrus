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
package optimus.platform.cm.internal

import scala.language.`3.4`
import scala.quoted.*

/** Helper macros for the CM object model's DynamicValueSet classes. */
object DynamicValueSetMacro {

  /** Finds all the predefined values in the DynamicValueSet object and returns them as a Seq[TDynamicValue] */
  transparent inline def findPredefinedValues: Any = ${ findPredefinedValuesImpl }
  transparent inline def findCaseObjectInstances: Any = ${ findCaseObjectInstancesImpl }

  private def module(using Quotes): quotes.reflect.Symbol = {
    import quotes.reflect.*
    Iterator.iterate(Symbol.spliceOwner)(_.owner).takeWhile(s => s.exists && !s.isPackageDef)
      .find(s => s.isClassDef && s.flags.is(Flags.Module))
      .getOrElse(report.errorAndAbort("this macro must be invoked from a top-level object"))
  }

  private def seq(using Quotes)(ts: List[quotes.reflect.Term]): Expr[Any] = {
    import quotes.reflect.*
    val elem = if (ts.isEmpty) TypeRepr.of[Nothing] else ts.map(_.tpe.widen).reduceLeft((a, b) => if (a =:= b) a else OrType(a, b)).widen
    elem.asType match {
      case '[t] =>
        val elems = Varargs(ts.map(_.asExprOf[t]))
        '{ Seq.apply[t]($elems*) }
    }
  }

  def findPredefinedValuesImpl(using Quotes): Expr[Any] = {
    import quotes.reflect.*
    val m = module
    val cls = m.companionClass
    seq(m.declaredFields.filter { s =>
      !s.flags.is(Flags.Synthetic) && !s.flags.is(Flags.Module) && s.name != "predefinedValues" &&
      This(m).select(s).tpe.widen.baseClasses.contains(cls)
    }.map(Ref(_)))
  }

  def findCaseObjectInstancesImpl(using Quotes): Expr[Any] = {
    import quotes.reflect.*
    val ms = module.declarations.filter(s =>
      s.isValDef && s.flags.is(Flags.Module) && !s.flags.is(Flags.Synthetic) && !s.companionClass.exists)
    seq(ms.map(Ref(_)))
  }
}
