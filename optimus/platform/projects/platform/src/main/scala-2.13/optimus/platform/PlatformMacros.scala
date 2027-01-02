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
package optimus.platform

import optimus.platform.internal.CopyMethodMacros
import optimus.platform.storable.Entity

import scala.annotation.compileTimeOnly
import scala.language.experimental.macros

private[platform] trait PlatformMacros {
  // noinspection ScalaUnusedSymbol (used in macros but IDE doesn't recognize that)
  final class CopyUnique[E <: Entity] private[platform] extends Dynamic {
    def applyDynamic(name: String)(args: Any*): E = macro CopyMethodMacros.copyUnique0Impl[E]
    def applyDynamicNamed(name: String)(args: (Any, Any)*): E = macro CopyMethodMacros.copyUniqueImpl[E]
  }

  implicit class EntityCopyOps[E <: Entity](e: E) {
    @compileTimeOnly("missing arglist for copyUnique")
    def copyUnique = new CopyUnique[E]
  }

  final class EventCopyUnique[E <: BusinessEvent] private[platform] extends Dynamic {
    def applyDynamic(name: String)(args: Any*): E = macro CopyMethodMacros.eventCopyUnique0Impl[E]
    def applyDynamicNamed(name: String)(args: (Any, Any)*): E = macro CopyMethodMacros.eventCopyUniqueImpl[E]
  }

  implicit class EventCopyOps[E <: BusinessEvent](e: E) {
    @compileTimeOnly("missing arglist for copyUnique")
    def copyUnique = new EventCopyUnique[E]
  }

  // noinspection ScalaUnusedSymbol (used in macros but IDE doesn't recognize that)
  def asNodePF[T1, R](pf: PartialFunction[T1, R]): OptimusPartialFunction[T1, R] =
    macro optimus.platform.internal.PartialFunctionMacro.pfToOpf[T1, R]
}
