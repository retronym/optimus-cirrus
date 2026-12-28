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

import optimus.platform.TemporalContext
import optimus.platform.bitemporal.EntityBitemporalSpace
import optimus.platform.dal.EntityEventModule.EntityOps
import optimus.platform.relational.LambdaReifier3
import optimus.platform.storable.Entity

import scala.quoted.*

object EntityOpsMacros {
  def bitemporalSpaceWithFilter[T <: Entity: Type](
      ops: Expr[EntityOps[T]],
      predicate: Expr[T => Boolean],
      from: Expr[Option[TemporalContext]],
      to: Expr[Option[TemporalContext]],
      resolver: Expr[BitemporalSpaceResolver])(using Quotes): Expr[EntityBitemporalSpace[T]] =
    LambdaReifier3.reifyOption(predicate) match {
      case Some(reified) => '{ EntityOps.getBitemporalSpaceWithFilter[T]($ops, $reified, $from, $to, $resolver) }
      case None          => quotes.reflect.report.errorAndAbort("the DAL cannot translate this predicate", predicate)
    }
}
