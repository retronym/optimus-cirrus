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

private[platform] trait AsNodeMacros { self: asNodeInnards =>
  inline def apply2[T1, T2, R](
      inline f: Function2[T1, T2, R]): NodeFunction2[T1, T2, R] = apply(f)
  inline def apply3[T1, T2, T3, R](
      inline f: Function3[T1, T2, T3, R]): NodeFunction3[T1, T2, T3, R] = apply(f)
  inline def apply4[T1, T2, T3, T4, R](
      inline f: Function4[T1, T2, T3, T4, R]): NodeFunction4[T1, T2, T3, T4, R] = apply(f)
  inline def apply5[T1, T2, T3, T4, T5, R](
      inline f: Function5[T1, T2, T3, T4, T5, R]): NodeFunction5[T1, T2, T3, T4, T5, R] = apply(f)
  inline def apply6[T1, T2, T3, T4, T5, T6, R](
      inline f: Function6[T1, T2, T3, T4, T5, T6, R]): NodeFunction6[T1, T2, T3, T4, T5, T6, R] = apply(f)
  inline def apply7[T1, T2, T3, T4, T5, T6, T7, R](
      inline f: Function7[T1, T2, T3, T4, T5, T6, T7, R]): NodeFunction7[T1, T2, T3, T4, T5, T6, T7, R] = apply(f)
}
