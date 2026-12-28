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

import optimus.platform.dal.DALMacros
import optimus.platform.internal.CopyMethodMacros
import optimus.platform.storable.Entity

import scala.language.dynamics

private[platform] trait DALMethods {
  inline def backReference[A <: Entity](inline f: A => Entity): Iterable[A] = ${ DALMacros.backReferenceImpl[A]('f) }

  final class Modify[E <: Entity](val entity: E) extends Dynamic {
    inline def applyDynamic(name: String)(inline args: Any*): Unit = ${ CopyMethodMacros.dalModify0Impl[E]('{ this.entity }, 'args) }
    inline def applyDynamicNamed(name: String)(inline args: (Any, Any)*): Unit = ${ CopyMethodMacros.dalModifyImpl[E]('{ this.entity }, 'args) }
  }

  def modify[E <: Entity](x: E): Modify[E] = new Modify[E](x)
}
