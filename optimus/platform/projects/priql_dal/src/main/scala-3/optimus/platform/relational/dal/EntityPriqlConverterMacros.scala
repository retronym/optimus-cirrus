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
package optimus.platform.relational.dal

import optimus.platform.dal.DalAPI
import optimus.platform.relational.PriqlConverter
import optimus.platform.storable.Entity
import optimus.platform.storable.EntityCompanionBase
import optimus.platform.storable.EntityReference

import scala.quoted.*

object EntityPriqlConverterMacros {

  /** Converts by the key of the entity, or by its reference if it has no key. */
  def entityPriqlConverterImpl[T: Type, U <: Entity: Type](using Quotes): Expr[PriqlConverter[T, U]] = {
    import quotes.reflect.*
    val (t, u) = (TypeRepr.of[T], TypeRepr.of[U])
    // Without this, the search below would find the macro again.
    val self = Symbol.requiredClass("optimus.platform.relational.dal.StorableConverterMacros").methodMember("entityPriqlConverter")
    def converter[K: Type]: Expr[PriqlConverter[T, K]] =
      Expr.summon[PriqlConverter[T, K]].getOrElse(report.errorAndAbort(s"no PriqlConverter from ${t.show} to ${Type.show[K]}"))
    if (t <:< u) '{ PriqlConverter.identityConverter[T & U, U].asInstanceOf[PriqlConverter[T, U]] }
    else
      Expr.summonIgnoring[PriqlConverter[T, U]](self*).getOrElse {
        val key = u.typeSymbol.methodMembers.find(_.annotations.exists(_.tpe.typeSymbol.fullName == "optimus.platform.key"))
        val companion = Ref(u.typeSymbol.companionModule).asExprOf[EntityCompanionBase[?]]
        val api = Expr.summon[DalAPI].getOrElse(report.errorAndAbort("no DalAPI in scope"))
        key.map(k => u.memberType(k).widenByName.finalResult) match {
          case Some(k) => k.asType match {
              case '[k] =>
                val conv = converter[k]
                '{ new EntityPriqlConverter[T, k, U]($conv, $companion)(using $api) }
            }
          case None =>
            val conv = converter[EntityReference]
            '{ new EntityReferencePriqlConverter[T, U]($conv, $companion)(using $api) }
        }
      }
  }
  extension (using Quotes)(t: quotes.reflect.TypeRepr) private def finalResult: quotes.reflect.TypeRepr = {
    import quotes.reflect.*
    t match {
      case m: MethodType => m.resType.finalResult
      case p: PolyType   => p.resType.finalResult
      case other         => other.widenByName
    }
  }
}
