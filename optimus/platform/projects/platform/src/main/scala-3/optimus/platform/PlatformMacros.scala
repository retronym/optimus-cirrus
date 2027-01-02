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

import scala.language.dynamics

private[platform] trait PlatformMacros {
  final class CopyUnique[E <: Entity] private[platform] (val entity: E) extends Dynamic {
    inline def applyDynamic(name: String)(inline args: Any*): E = ${ CopyMethodMacros.copyUnique0Impl[E]('{ this.entity }, 'args, '{ false }) }
    inline def applyDynamicNamed(name: String)(inline args: (Any, Any)*): E = ${ CopyMethodMacros.copyUniqueImpl[E]('{ this.entity }, 'args, '{ false }) }
  }

  implicit class EntityCopyOps[E <: Entity](e: E) {
    def copyUnique = new CopyUnique[E](e)
  }

  final class EventCopyUnique[E <: BusinessEvent] private[platform] (val entity: E) extends Dynamic {
    inline def applyDynamic(name: String)(inline args: Any*): E = ${ CopyMethodMacros.copyUnique0Impl[E]('{ this.entity }, 'args, '{ true }) }
    inline def applyDynamicNamed(name: String)(inline args: (Any, Any)*): E = ${ CopyMethodMacros.copyUniqueImpl[E]('{ this.entity }, 'args, '{ true }) }
  }

  implicit class EventCopyOps[E <: BusinessEvent](e: E) {
    def copyUnique = new EventCopyUnique[E](e)
  }

  // noinspection ScalaUnusedSymbol (used in macros but IDE doesn't recognize that)
  inline def asNodePF[T1, R](inline pf: PartialFunction[T1, R]): OptimusPartialFunction[T1, R] =
    ${ optimus.platform.internal.PartialFunctionMacro.pfToOpf[T1, R]('pf) }
}
