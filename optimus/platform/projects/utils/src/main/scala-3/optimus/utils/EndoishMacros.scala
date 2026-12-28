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
package optimus.utils

import scala.annotation.targetName

private[utils] trait OptishMacros extends Any {
  def b: Boolean

  /**
   * boolExpr -?> something = if(boolExpr) Some(something) else None
   */
  inline def so[T](inline t: T): Option[T] = if (b) Some(t) else None
}

private[utils] trait EndoishMacros[T] extends Any {
  def t: T

  /**
   * A.k.a. pipe forward in F#. x |> f |> g |> h == h(g(f(x))
   */
  inline def |>[U](inline f: T => U): U = f(t)
  inline def pipe[U](inline f: T => U): U = f(t)

  // Transform if a condition is met:
  //   myList.applyIf(doScaleUp)(_.map(x => 100*x))
  inline def applyIf[U >: T](inline cond: Boolean)(inline f: T => U): U = { val x = t; if (cond) f(x) else x }

  // Transform in one of two ways, based on condition:
  //   myList.applyOr(scaleUpOrDrop)(_.map(x => 100*x))(_.filter(myPred))
  inline def applyOr[U >: T](inline cond: Boolean)(inline f: T => U)(inline g: T => U): U = {
    val x = t; if (cond) f(x) else g(x)
  }

  // Transform if a predicate is met:
  //   myList.applyIf(pred(_))(_.map(x => 100*x))
  @targetName("applyIfPredicate")
  inline def applyIf[U >: T](inline cond: T => Boolean)(inline f: T => U): U = { val x = t; if (cond(x)) f(x) else x }
}

private[utils] trait EndoListMacros[A] extends Any {
  def l: List[A]

  // note: operators must begin and end with : to have both the right associativity and precedence

  /**
   * The candidatePrependeeExpr will be evaluated and prepended only if booleanExpr is true. otherPrependee ::
   * booleanExpression.so(candidatePrependeeExpr) :?: someList
   */
  @targetName("prependIfDefined")
  inline def :?:[B >: A](b: Option[B]): List[B] = if (b.isDefined) b.get :: l else l

  /**
   * The candidatePrependeeExpr will be evaluated, and prepended if it is not null. otherPrependee ::
   * possiblyNullPrependee :?: someListbbb
   */
  inline def :?:[B >: A](b: B): List[B] = if (b.asInstanceOf[AnyRef] ne null) b :: l else l
}
