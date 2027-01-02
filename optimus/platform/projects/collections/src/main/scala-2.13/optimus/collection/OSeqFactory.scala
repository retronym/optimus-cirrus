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
package optimus.collection

import scala.annotation.compileTimeOnly
import scala.collection.SeqFactory

private[collection] abstract class OSeqFactory extends SeqFactory.Delegate(OptimusSeq) {
  @compileTimeOnly("Use OSeq.emptySeq[T] instead, as of Scala 2.13 OSeq.empty cannot accept a ClassTag")
  override def empty[A]: OptimusSeq[A] = throw new UnsupportedOperationException()
}
