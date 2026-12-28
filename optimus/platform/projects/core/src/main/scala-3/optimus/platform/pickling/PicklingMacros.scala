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
package optimus.platform.pickling

import scala.language.`3.4`

import scala.quoted.*

object PicklingMacros {
  inline def findPickler[T](inline t: T): Pickler[T] = ${ findPicklerImpl[T] }

  def findPicklerImpl[T: Type](using q: Quotes): Expr[Pickler[T]] = {
    import q.reflect.*
    val tpe = TypeRepr.of[T].dealias
    if (tpe.typeArgs.isEmpty && !(tpe <:< TypeRepr.of[Enumeration#Value]))
      '{ Registry.unsafePicklerOfClass(${ Literal(ClassOfConstant(tpe)).asExprOf[Class[T]] }).asInstanceOf[Pickler[T]] }
    else {
      val tag = Expr.summon[optimus.reflect.universe.TypeTag[T]].getOrElse(report.errorAndAbort(s"No TypeTag for ${tpe.show}"))
      '{ Registry.picklerOf[T](using $tag) }
    }
  }
}
