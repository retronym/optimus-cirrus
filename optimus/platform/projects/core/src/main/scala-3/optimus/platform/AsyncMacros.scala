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

import optimus.platform.internal.PartialFunctionMacro
import optimus.scalacompat.collection.BuildFrom

private[platform] trait OptAsyncMacros[A] { self: OptAsync[A] =>
  inline def collect[B](inline pf: PartialFunction[A, B]): Option[B] =
    collectPF[B](PartialFunctionMacro.toOpf[A, B](pf))
}

private[platform] trait AsyncBaseMacros[A, CC <: Iterable[A]] { self: AsyncBase[A, CC] =>
  inline def collect[B, That](inline pf: PartialFunction[A, B])(implicit cbf: BuildFrom[CC, B, That]): That =
    collectPF[B, That](PartialFunctionMacro.toOpf[A, B](pf))(cbf)
  inline def collectFirst[B](inline pf: PartialFunction[A, B]): Option[B] =
    collectFirstPF[B](PartialFunctionMacro.toOpf[A, B](pf))
}
