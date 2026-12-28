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
package optimus.graph

import optimus.platform.BusinessEvent
import optimus.platform.storable.{Entity, Storable}

/** The counterpart of PropertyInfoTypes for keys and indexes. The plugin replaces every call with a constructor call. */
object IndexPropertyInfoTypes {
  def base0[E <: Storable, R](name: String, flags: Long, f: E => R): BaseIndexPropertyInfo[E, R] = ???
  def unique0[E <: Entity, R](name: String, flags: Long, f: E => R): UniqueIndexPropertyInfo[E, R] = ???
  def index0[E <: Entity, R](name: String, flags: Long, f: E => R): IndexPropertyInfo[E, R] = ???
  def eref0[E <: Entity, R](name: String, flags: Long, f: E => R): IndexPropertyInfoForErefFilter[E, R] = ???
  def eventUnique0[E <: BusinessEvent, R](name: String, flags: Long, f: E => R): EventUniqueIndexPropertyInfo[E, R] = ???
  def eventIndex0[E <: BusinessEvent, R](name: String, flags: Long, f: E => R): EventIndexPropertyInfo[E, R] = ???
  def linkedVal0[E <: Entity, R](name: String, flags: Long, f: E => R): Child2ParentReallyNontweakablePropertyInfo[E, R] = ???
  def linked0[E <: Entity, R](name: String, flags: Long, f: E => R): Child2ParentPropertyInfo0[E, R] = ???
  def linkedTwk0[E <: Entity, R](name: String, flags: Long, f: E => R): Child2ParentTwkPropertyInfo0[E, R] = ???
}
