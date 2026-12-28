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

import optimus.platform.relational._
import optimus.platform.relational.aggregation._
import optimus.platform.relational.pivot.PivotTableMacros
import optimus.platform.relational.tree._

import scala.language.experimental.macros
import scala.math.Ordering

private[platform] trait QueryMacroMethods[+T] {
  /**
   * Projects each item of a relation into a new form using the selector function 'f'
   */
  final def map[U](f: T => U)(implicit resultType: TypeInfo[U], pos: MethodPosition): Query[U] =
    macro QueryMacros.map[T, U]

  /**
   * Projects each item of a relation to an 'F[U]' which could be further converted to relation using 'conv' and
   * combines the resulting relations into one relation
   */
  final def flatMap[U, F[_]](
      f: T => F[U])(implicit conv: QueryConverter[U, F], resultType: TypeInfo[U], pos: MethodPosition): Query[U] =
    macro QueryMacros.flatMap[T, U, F]

  /**
   * Filters a relation of items based on predicator 'p'
   */
  final def filter(p: T => Boolean)(implicit pos: MethodPosition): Query[T] = macro QueryMacros.filter[T]

  /**
   * Same as filter method in this implementation, invoked by 'for comprehension'
   */
  final def withFilter(p: T => Boolean)(implicit pos: MethodPosition): Query[T] = macro QueryMacros.filter[T]

  /**
   * Groups the items of a relation according to a specified key selector function 'f'.
   */
  final def groupBy[U](f: T => U)(implicit keyType: TypeInfo[U], pos: MethodPosition): GroupQuery[U, Query[T]] =
    macro QueryMacros.groupBy[T, U]

  /**
   * Aggregate the items: first group them according to GroupKeyType then applying f to sub group of GroupValueType to
   * generate a value of AggregateType
   */
  final def aggregateBy[GroupKeyType >: T, GroupValueType >: T, AggregateType](
      f: Query[GroupValueType] => AggregateType)(implicit
      groupKeyType: TypeInfo[GroupKeyType],
      groupValueType: TypeInfo[GroupValueType],
      aggregateType: TypeInfo[AggregateType],
      pos: MethodPosition): Query[GroupKeyType with AggregateType] =
    macro QueryMacros.aggregateByExplicit[T, GroupKeyType, GroupValueType, AggregateType]

  /**
   * Aggregate the items: first group them according to GroupKeyType then applying implicit aggregators provided by user
   * to sub group of GroupValueType to generate a value of AggregateType
   */
  final def aggregateByImplicit[GroupKeyType >: T, GroupValueType >: T, AggregateType](implicit
      groupKeyType: TypeInfo[GroupKeyType],
      groupValueType: TypeInfo[GroupValueType],
      aggregateType: TypeInfo[AggregateType],
      pos: MethodPosition): Query[GroupKeyType with AggregateType] =
    macro QueryMacros.aggregateByImplicit[T, GroupKeyType, GroupValueType, AggregateType]

  /**
   * The extend operator will convert the relation to a dynamic type and extend it.
   */
  final def extend[U](field: String, f: DynamicObject => U)(implicit
      fieldType: TypeInfo[U],
      pos: MethodPosition): Query[DynamicObject] = macro QueryMacros.extend[T, U]

  /**
   * The shapeTo operator will shape one relation to another type and at the same time retain the columns of the
   * original type.
   */
  final def shapeTo[U](f: DynamicObject => U)(implicit shapeToType: TypeInfo[U], pos: MethodPosition): Query[U] =
    macro QueryMacros.shapeTo[T, U]

  /**
   * We have some limitations: all types have to be trait, otherwise it will throw RuntimeException.
   *
   * T: could be: A with B with C with ..., all type should be interface or trait.
   *
   * U : could be: A with B with ..., all types should be interface or trait.
   *
   * E.g.
   *
   * {{{
   * trait ExtendTrait
   * trait MyResult
   * class MyResultImpl
   * }}}
   *
   * Note: we have to explicitly convert type from MyResultImpl to MyResult
   *
   * {{{
   * val data = Set(MyResultImpl(1),MyResultImpl(2))
   * val relation : Relation[MyResult] = from(data)
   * val q = relation.extendTyped(r => new ExtendTrait{def value=r.v})
   * }}}
   */
  final def extendTyped[U](f: T => U)(implicit extensionType: TypeInfo[U], pos: MethodPosition): Query[T with U] =
    macro QueryMacros.extendTyped[T, U]

  /**
   * Same as extendTyped
   */
  final def extendTypedValue[U](extVal: U)(implicit extensionType: TypeInfo[U], pos: MethodPosition): Query[T with U] =
    macro QueryMacros.extendTypedValue[T, U]

  /**
   * Either replaces or extends the relation with coordinates from U
   */
  final def extendTypedOrReplaceValue[U](
      value: U)(implicit extensionOrReplaceType: TypeInfo[U], pos: MethodPosition): Query[T with U] =
    macro QueryMacros.extendTypedOrReplaceValue[T, U]

  /**
   * The replace operator will replace the value of existing coordinates in the relation.
   */
  final def replace[U >: T](f: T => U)(implicit replaceType: TypeInfo[U], pos: MethodPosition): Query[T] =
    macro QueryMacros.replace[T, U]

  /**
   * Same as replace operator
   */
  final def replaceValue[U >: T](repVal: U)(implicit replaceType: TypeInfo[U], pos: MethodPosition): Query[T] =
    macro QueryMacros.replaceValue[T, U]

  /**
   * Same as TabularBase sortBy
   */
  final def sortBy[U](f: T => U)(implicit ordering: Ordering[U], sortType: TypeInfo[U], pos: MethodPosition): Query[T] =
    macro QueryMacros.sortBy[T, U]

  /**
   * Returns the aggregate value of a sequence of T according to given aggregator
   */
  final def aggregate[U >: T](aggregator: Aggregator[U]): aggregator.Result = macro QueryMacros.aggregate1[T, U]

  /**
   * Invokes a projection function on each element and returns the aggregate resulting value according to given
   * aggregator
   */
  final def aggregate[U](f: T => U)(aggregator: Aggregator[U])(implicit aggregateType: TypeInfo[U]): aggregator.Result =
    macro QueryMacros.aggregate2[T, U]

  final def reduce[U >: T](op: (U, U) => U): U = macro QueryMacros.reduce[T, U]

  final def foldLeft[U](z: U)(op: (U, T) => U): U = macro QueryMacros.foldLeft[T, U]

  final def sum[U](f: T => U)(implicit sum: Sum[U]): U = macro QueryMacros.sum[T, U]

  /**
   * Computes the average of a sequence of T values
   */
  final def average[U >: T](implicit avg: Avg[U]): avg.Result = macro QueryMacros.average1[T, U]

  /**
   * Computes the average of a sequence of T values that is obtained by invoking a projection function on each element
   * of the input sequence
   */
  final def average[U](f: T => U)(implicit avg: Avg[U]): avg.Result = macro QueryMacros.average2[T, U]

  /**
   * Compute the variance of a sequence of T values (implicit value defaults to sample variance)
   */
  final def variance[U >: T](implicit v: Variance[U]): v.Result = macro QueryMacros.variance1[T, U]

  final def variance[U](f: T => U)(implicit v: Variance[U]): v.Result = macro QueryMacros.variance2[T, U]

  /**
   * Compute the standard deviation of a sequence of T values (implicit value defaults to sample stddev)
   */
  final def stddev[U >: T](implicit stdDev: StandardDeviation[U]): stdDev.Result = macro QueryMacros.stddev1[T, U]

  final def stddev[U](f: T => U)(implicit stdDev: StandardDeviation[U]): stdDev.Result = macro QueryMacros.stddev2[T, U]

  /**
   * Correlation coefficient (default to use PearsonsCorrelation)
   */
  final def corr(x: T => Double, y: T => Double)(implicit cor: Correlation[Double]): Double = macro QueryMacros.corr[T]

  /**
   * Invokes a projection function on each element and returns the minimum resulting value
   */
  final def min[U](f: T => U)(implicit min: Min[U]): U = macro QueryMacros.min[T, U]

  /**
   * Invokes a projection function on each element and returns the maximum resulting value
   */
  final def max[U](f: T => U)(implicit max: Max[U]): U = macro QueryMacros.max[T, U]

  /**
   * Returns a Long that represents the number of elements in a sequence that satisfy a condition
   */
  final def count(f: T => Boolean): Long = macro QueryMacros.count[T]

  /**
   * return PivotQuery and do pivot calculation later on this pivot query
   */
  final def pivotOn[U](pivotOnLambda: T => U): Any = macro PivotTableMacros.pivotOn[T, U, T]

  final def pivotOnTyped[PivotOnType >: T]: Any = macro PivotTableMacros.pivotOnTyped[T, PivotOnType, T]
}

private[platform] trait JoinQueryMacroMethods[+L, +R] {
  def on(f: (L, R) => Boolean): JoinQuery[L, R] = macro QueryMacros.on[L, R]

  def onNatural: NaturalJoinQuery[L, R] = macro QueryMacros.onNatural[L, R]

  /**
   * since L is covariant, we cannot put R => L in withLeftDefault's input parameter. It makes sense to outer join, if
   * it is right outer join [A1, B1] which A1 derives from A, B1 derives from B, while left default lambda is A1 => B2
   * (B2 derives B), some output will be [A1, B2] which is incorrect. But it could be [A1, B].
   */
  def withLeftDefault[B >: L](f: R => B)(implicit b: TypeInfo[B], pos: MethodPosition): JoinQuery[B, R] =
    macro QueryMacros.withLeftDefault[B, R]

  def withRightDefault[B >: R](f: L => B)(implicit b: TypeInfo[B], pos: MethodPosition): JoinQuery[L, B] =
    macro QueryMacros.withRightDefault[L, B]
}

private[platform] trait NaturalJoinQueryMacroMethods[+L, +R] {
  def withLeftDefault[B >: L](f: R => B)(implicit b: TypeInfo[B], pos: MethodPosition): NaturalJoinQuery[B, R] =
    macro QueryMacros.withLeftDefaultNatural[B, R]

  def withRightDefault[B >: R](f: L => B)(implicit b: TypeInfo[B], pos: MethodPosition): NaturalJoinQuery[L, B] =
    macro QueryMacros.withRightDefaultNatural[B, R]
}

private[platform] trait GroupQueryMacroMethods[+T, +U] {
  /**
   * Transforms this group relation by applying 'f' to every value.
   */
  final def mapValues[S](f: U => S)(implicit resultType: TypeInfo[S], pos: MethodPosition): GroupQuery[T, S] =
    macro QueryMacros.mapValues[T, U, S]
}
