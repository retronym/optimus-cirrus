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
package optimus.platform.dal

import scala.language.`3.4`
import optimus.platform.internal.MacroTrees
import optimus.platform.internal.OptimusReporter
import optimus.tools.scalacplugins.entity.reporter.DALAlarms
import optimus.platform.storable.Entity
import optimus.platform.storable.Key

import scala.quoted.*

object DALMacros {
  def backReferenceImpl[A <: Entity: Type](f: Expr[A => Entity])(using Quotes): Expr[Iterable[A]] = {
    import quotes.reflect.*
    val body = MacroTrees.body(f.asTerm)
    val property = MacroTrees.selected(f)
    val self = This(MacroTrees.enclosingClass)
    if (!(self.tpe <:< body.tpe.widen))
      OptimusReporter.abort(DALAlarms.BACK_REFERENCE_TYPE_MISMATCH(self.tpe.widen.show, body.tpe.widen.show), body.asExpr)
    val companion = TypeRepr.of[A].typeSymbol.companionModule
    if (companion.moduleClass.fieldMember(property) == Symbol.noSymbol && companion.moduleClass.methodMember(property).isEmpty)
      OptimusReporter.abort(DALAlarms.NO_PROPERTY_IN_COMPANION(property, companion.fullName), body.asExpr)
    val info = Select.unique(Ref(companion), property)
    if (info.tpe.widen.typeSymbol.methodMember("makeKey").isEmpty)
      OptimusReporter.abort(DALAlarms.MUST_INDEX_PROPERTY(info.show), body.asExpr)
    val key = Select.overloaded(info, "makeKey", Nil, List(self)).asExprOf[Key[A]]
    val entity = self.asExprOf[Entity]
    '{ DALImpl.resolver.findByIndex($key, $entity.dal$temporalContext) }
  }
}
