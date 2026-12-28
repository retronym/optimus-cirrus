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

import optimus.entity.EntityInfoRegistry
import optimus.platform.dal.DalAPI
import optimus.platform.BusinessEvent
import optimus.platform.Query
import optimus.platform.QueryConverter
import optimus.platform.QueryProvider
import optimus.platform.RelationKey
import optimus.platform.relational.KeyPropagationPolicy
import optimus.platform.relational.PriqlConverter
import optimus.platform.relational.tree.MethodPosition
import optimus.platform.relational.tree.TypeInfo
import optimus.platform.storable.Entity
import optimus.platform.storable.EntityCompanionBase
import optimus.platform.storable.EventCompanionBase

trait StorableConverterImplicits extends StorableConverterMacros { self: DalAPI =>
  def mkEntityConverter[E <: Entity]: QueryConverter[E, EntityCompanionBase] = new EntityConverter[E]
  private class EntityConverter[E <: Entity] extends QueryConverter[E, EntityCompanionBase] {
    def convert[T <: E](src: EntityCompanionBase[T], key: RelationKey[T], p: QueryProvider)(implicit
        itemType: TypeInfo[T],
        pos: MethodPosition): Query[T] = {
      val keyPolicy = p match {
        case x: KeyPropagationPolicy => x
        case _                       => KeyPropagationPolicy.NoKey
      }
      val e = DALProvider[T](src.info, key, pos, self, keyPolicy)
      p.createQuery(e)
    }
  }

  def mkEntityClassConverter[E <: Entity]: QueryConverter[E, Class] = new EntityClassConverter[E]
  private class EntityClassConverter[E <: Entity] extends QueryConverter[E, Class] {
    def convert[T <: E](src: Class[T], key: RelationKey[T], p: QueryProvider)(implicit
        itemType: TypeInfo[T],
        pos: MethodPosition): Query[T] = {
      val entity = EntityInfoRegistry.getCompanion(src).asInstanceOf[EntityCompanionBase[T]]
      val keyPolicy = p match {
        case x: KeyPropagationPolicy => x
        case _                       => KeyPropagationPolicy.NoKey
      }
      val e = DALProvider[T](entity.info, key, pos, self, keyPolicy)
      p.createQuery(e)
    }
  }

  def mkEventConverter[E <: BusinessEvent]: QueryConverter[E, EventCompanionBase] = new EventConverter[E]
  private class EventConverter[E <: BusinessEvent] extends QueryConverter[E, EventCompanionBase] {
    def convert[T <: E](src: EventCompanionBase[T], key: RelationKey[T], p: QueryProvider)(implicit
        itemType: TypeInfo[T],
        pos: MethodPosition): Query[T] = {
      val e = EventMultiRelation[T](src.info, key, pos)(itemType, self)
      p.createQuery(e)
    }
  }

  def mkEventClassConverter[E <: BusinessEvent]: QueryConverter[E, Class] = new EventClassConverter[E]
  private class EventClassConverter[E <: BusinessEvent] extends QueryConverter[E, Class] {
    def convert[T <: E](src: Class[T], key: RelationKey[T], p: QueryProvider)(implicit
        itemType: TypeInfo[T],
        pos: MethodPosition): Query[T] = {

      val event = EntityInfoRegistry.getCompanion(src).asInstanceOf[EventCompanionBase[T]]

      val e = EventMultiRelation[T](event.info, key, pos)(itemType, self)
      p.createQuery(e)
    }
  }
}
