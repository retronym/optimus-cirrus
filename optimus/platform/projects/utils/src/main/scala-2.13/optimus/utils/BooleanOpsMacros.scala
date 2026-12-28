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
package optimus.utils

import scala.language.experimental.macros
import scala.reflect.macros.blackbox

private[utils] trait BooleanOpsMacros {
  def _value: Boolean
  // a fyne thyngge from scala-z (but there it's called ??; this is clearer)
  def opt[T](t: => T): Option[T] = macro BooleanOpsMacros.opt[T]
}

object BooleanOpsMacros {
  // this one is macrotastic for the same reason that Boolean#map and so on is inlined by the plugin
  type OptContext = blackbox.Context { type PrefixType = BooleanOpsMacros }
  def opt[T](c: OptContext)(t: c.Expr[T]): c.Expr[Option[T]] =
    c.universe.reify(if (c.prefix.splice._value) Some(t.splice) else None)
}
