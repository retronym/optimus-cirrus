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

import scala.language.experimental.macros

private[platform] trait AsNodeMacros {
  def apply2[T1, T2, R](f: Function2[T1, T2, R]): NodeFunction2[T1, T2, R] =
    macro AsNodeMacros.applyNImpl
  def apply3[T1, T2, T3, R](f: Function3[T1, T2, T3, R]): NodeFunction3[T1, T2, T3, R] =
    macro AsNodeMacros.applyNImpl
  def apply4[T1, T2, T3, T4, R](f: Function4[T1, T2, T3, T4, R]): NodeFunction4[T1, T2, T3, T4, R] =
    macro AsNodeMacros.applyNImpl
  def apply5[T1, T2, T3, T4, T5, R](f: Function5[T1, T2, T3, T4, T5, R]): NodeFunction5[T1, T2, T3, T4, T5, R] =
    macro AsNodeMacros.applyNImpl
  def apply6[T1, T2, T3, T4, T5, T6, R](
      f: Function6[T1, T2, T3, T4, T5, T6, R]): NodeFunction6[T1, T2, T3, T4, T5, T6, R] =
    macro AsNodeMacros.applyNImpl
  def apply7[T1, T2, T3, T4, T5, T6, T7, R](
      f: Function7[T1, T2, T3, T4, T5, T6, T7, R]): NodeFunction7[T1, T2, T3, T4, T5, T6, T7, R] =
    macro AsNodeMacros.applyNImpl
}

object AsNodeMacros {
  def applyNImpl(
      c: scala.reflect.macros.blackbox.Context
  )(f: c.Tree): c.Tree = {
    import c.universe._
    c.macroApplication match {
      case Apply(TypeApply(Select(qual /*asNode|asAsync*/, /*applyN*/ _), _), _) =>
        q"$qual.apply($f)"
    }
  }
}
