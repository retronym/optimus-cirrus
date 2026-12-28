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

private[platform] trait NodeTryMacros[+T] {
  /*
    1. If recovery partial function is defined and succeeds, complete with its result.
    2. If recovery partial function is not defined, complete with original exception.
    3. If recovery partial function has exception, complete with new exception.
   */
  inline def apply[U >: T](inline pf: PartialFunction[Throwable, U]): U =
    asInstanceOf[NodeTryImpl[T]].recoverAndGetPF[U](PartialFunctionMacro.toOpf[Throwable, U](pf))
  inline def getOrRecover[U >: T](inline pf: PartialFunction[Throwable, U]): U =
    asInstanceOf[NodeTryImpl[T]].recoverAndGetPF[U](PartialFunctionMacro.toOpf[Throwable, U](pf))

  inline def recover[U >: T](inline pf: PartialFunction[Throwable, U]): NodeTry[U] =
    asInstanceOf[NodeTryImpl[T]].recoverPF[U](PartialFunctionMacro.toOpf[Throwable, U](pf))
  inline def recoverWith[U >: T](inline pf: PartialFunction[Throwable, NodeTry[U]]): NodeTry[U] =
    asInstanceOf[NodeTryImpl[T]].recoverWithPF[U](PartialFunctionMacro.toOpf[Throwable, NodeTry[U]](pf))
}
