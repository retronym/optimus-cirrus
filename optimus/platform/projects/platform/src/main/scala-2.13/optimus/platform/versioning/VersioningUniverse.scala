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

import scala.reflect.api.Universe

/** The universe that VersioningUtilsBase reads types from: a macro's own, or the runtime one. */
private[optimus] trait VersioningUniverse {
  type U <: Universe with Singleton
  val u: U
  import u._

  protected def hasCustomPickling(embeddableAnnotation: Tree): Boolean = embeddableAnnotation match {
    case q"new $embeddable(customPickling=$_)" => true
    case _                                     => false
  }
}
