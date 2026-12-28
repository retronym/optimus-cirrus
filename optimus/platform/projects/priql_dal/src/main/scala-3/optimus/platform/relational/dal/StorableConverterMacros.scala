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

import optimus.platform.BusinessEvent
import optimus.platform.QueryConverter
import optimus.platform.internal.OptimusReporter
import optimus.platform.relational.PriqlConverter
import optimus.platform.storable.Entity
import optimus.platform.storable.EntityCompanionBase
import optimus.platform.storable.EventCompanionBase
import optimus.tools.scalacplugins.entity.reporter.RelationalAlarms

import scala.quoted.*

private[dal] trait StorableConverterMacros { self: StorableConverterImplicits =>
  import StorableConverterMacros._
  import EntityPriqlConverterMacros._

  implicit inline def entityPriqlConverter[T, U <: Entity]: PriqlConverter[T, U] = ${ entityPriqlConverterImpl[T, U] }

  implicit inline def entityConverter[E <: Entity]: QueryConverter[E, EntityCompanionBase] = ${ converter[E, EntityCompanionBase]('{ mkEntityConverter[E] }) }
  implicit inline def entityClassConverter[E <: Entity]: QueryConverter[E, Class] = ${ converter[E, Class]('{ mkEntityClassConverter[E] }) }
  implicit inline def eventConverter[E <: BusinessEvent]: QueryConverter[E, EventCompanionBase] = ${ converter[E, EventCompanionBase]('{ mkEventConverter[E] }) }
  implicit inline def eventClassConverter[E <: BusinessEvent]: QueryConverter[E, Class] = ${ converter[E, Class]('{ mkEventClassConverter[E] }) }
}

object StorableConverterMacros {
  def converter[T: Type, F[_]: Type](e: Expr[QueryConverter[T, F]])(using Quotes): Expr[QueryConverter[T, F]] = {
    import quotes.reflect.*
    val sym = TypeRepr.of[T].typeSymbol
    if (sym.annotations.exists(_.tpe.typeSymbol.fullName == "optimus.platform.annotations.noDalPriql"))
      OptimusReporter.abort(RelationalAlarms.NOPRIQL_ERROR(sym.fullName, sym.name))
    e
  }
}
