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
package optimus.platform.relational

import optimus.platform._
import optimus.platform.relational.tree._

import scala.language.experimental.macros

private[platform] trait RelationalMacroMethods {
  /**
   * this method is used to define custom aggregation rule to some fields in trait T using an anonymous class format.
   * this aggregation is T -> T mapping, so if there are fields which does not appear in the anonymous class definition,
   * priql will use default aggregation rule to these fields.
   *
   * trait Book { def name: String def price: Float } (q: Query[Book]) => new { def price = q.avg(_.price) }
   */
  def customAggregate[T](f: Query[T] => AnyRef): NodeFunction1[Query[T], T] = macro QueryMacros.customAggregate[T]

  /**
   * Produce LambdaElement which represents the given scala lambda: f. It will always partial-evaluate the constant
   * sub-tree (e.g. 1+1 will become 2 in the result tree).
   *
   * If the lambda is too complex, this method returns None
   */
  def reifyLambda[T](f: T): Option[LambdaElement] = macro QueryMacros.reifyLambda[T]
}
