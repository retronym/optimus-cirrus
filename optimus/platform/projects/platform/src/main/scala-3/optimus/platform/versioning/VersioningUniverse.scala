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
package optimus.platform.versioning

import optimus.reflect.universe
import optimus.reflect.universe._

/** The universe that VersioningUtilsBase reads types from. Macros use FieldTypeMacro instead. */
private[optimus] trait VersioningUniverse {
  type U = universe.type
  val u: U = universe

  protected def hasCustomPickling(embeddableAnnotation: Tree): Boolean = embeddableAnnotation match {
    case Apply(_, List(NamedArg(name, _))) => name.toString == "customPickling"
    case _                                 => false
  }
}
