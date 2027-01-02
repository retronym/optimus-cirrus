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

import scala.math.Ordering

private[platform] trait QueryMacroMethods[+T] { self: Query[T] =>

  /**
   * Projects each item of a relation into a new form using the selector function 'f'
   */
  final inline def map[U](inline f: T => U)(implicit resultType: TypeInfo[U], inline pos: MethodPosition): Query[U] =
    ${ QM.map[T, U]('this, 'f, 'resultType, 'pos) }

  /**
   * Projects each item of a relation to an 'F[U]' which could be further converted to relation using 'conv' and
   * combines the resulting relations into one relation
   */
  final inline def flatMap[U, F[_]](
      inline f: T => F[U])(implicit conv: QueryConverter[U, F], resultType: TypeInfo[U], inline pos: MethodPosition): Query[U] =
    QueryOps[T](this).flatMap[U, F](QM.rowLambda1[T, F[U]](f))(conv, resultType, pos)

  /**
   * Filters a relation of items based on predicator 'p'
   */
  final inline def filter(inline p: T => Boolean)(implicit inline pos: MethodPosition): Query[T] =
    QueryOps[T](this).filter(QM.lambda1[T, Boolean](p))(pos)

  /**
   * Same as filter method in this implementation, invoked by 'for comprehension'
   */
  final inline def withFilter(inline p: T => Boolean)(implicit inline pos: MethodPosition): Query[T] =
    QueryOps[T](this).filter(QM.lambda1[T, Boolean](p))(pos)

  /**
   * Groups the items of a relation according to a specified key selector function 'f'.
   */
  final inline def groupBy[U](inline f: T => U)(
      implicit keyType: TypeInfo[U], inline pos: MethodPosition): GroupQuery[U, Query[T]] =
    QueryOps[T](this).groupBy[U](QM.lambda1[T, U](f))(keyType, pos)

  /**
   * Aggregate the items: first group them according to GroupKeyType then applying f to sub group of GroupValueType to
   * generate a value of AggregateType
   */
  final inline def aggregateBy[GroupKeyType >: T, GroupValueType >: T, AggregateType](
      inline f: Query[GroupValueType] => AggregateType)(implicit
      groupKeyType: TypeInfo[GroupKeyType],
      groupValueType: TypeInfo[GroupValueType],
      aggregateType: TypeInfo[AggregateType],
      inline pos: MethodPosition): Query[GroupKeyType with AggregateType] = {
    QM.assertNotFinal[AggregateType]
    QM.assertNotFinal[GroupKeyType]
    QueryOps[T](this).aggregateByExplicit[GroupKeyType, GroupValueType, AggregateType](
      QM.lambda1[Query[GroupValueType], AggregateType](f))(groupKeyType, groupValueType, aggregateType, pos)
  }

  /**
   * Aggregate the items: first group them according to GroupKeyType then applying implicit aggregators provided by user
   * to sub group of GroupValueType to generate a value of AggregateType
   */
  final inline def aggregateByImplicit[GroupKeyType >: T, GroupValueType >: T, AggregateType](implicit
      groupKeyType: TypeInfo[GroupKeyType],
      groupValueType: TypeInfo[GroupValueType],
      aggregateType: TypeInfo[AggregateType],
      inline pos: MethodPosition): Query[GroupKeyType with AggregateType] =
    ${
      AggregateMacros.byImplicit[T, GroupKeyType, GroupValueType, AggregateType](
        'this, 'groupKeyType, 'groupValueType, 'aggregateType, 'pos)
    }

  /**
   * The extend operator will convert the relation to a dynamic type and extend it.
   */
  final inline def extend[U](field: String, inline f: DynamicObject => U)(implicit
      fieldType: TypeInfo[U],
      inline pos: MethodPosition): Query[DynamicObject] =
    QueryOps[T](this).extend[U](field, QM.clientLambda1[DynamicObject, U](f))(fieldType, pos)

  /**
   * The shapeTo operator will shape one relation to another type and at the same time retain the columns of the
   * original type.
   */
  final inline def shapeTo[U](inline f: DynamicObject => U)(
      implicit shapeToType: TypeInfo[U], inline pos: MethodPosition): Query[U] =
    QueryOps[T](this).shapeTo[U](QM.clientRowLambda1[DynamicObject, U](f))(shapeToType, pos)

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
  final inline def extendTyped[U](inline f: T => U)(
      implicit extensionType: TypeInfo[U], inline pos: MethodPosition): Query[T with U] = {
    QM.assertNotFinal[T]
    QM.assertNotFinal[U]
    QueryOps[T](this).extendTyped[U](QM.clientLambda1[T, U](f))(extensionType, pos)
  }

  /**
   * Same as extendTyped
   */
  final inline def extendTypedValue[U](extVal: U)(
      implicit extensionType: TypeInfo[U], inline pos: MethodPosition): Query[T with U] = {
    QM.assertNotFinal[T]
    QM.assertNotFinal[U]
    QueryOps[T](this).extendTypedValue[U](extVal)(extensionType, pos)
  }

  /**
   * Either replaces or extends the relation with coordinates from U
   */
  final inline def extendTypedOrReplaceValue[U](
      value: U)(implicit extensionOrReplaceType: TypeInfo[U], inline pos: MethodPosition): Query[T with U] = {
    QM.assertNotFinal[T]
    QM.assertNotFinal[U]
    QueryOps[T](this).extendTypedOrReplaceValue[U](value)(extensionOrReplaceType, pos)
  }

  /**
   * The replace operator will replace the value of existing coordinates in the relation.
   */
  final inline def replace[U >: T](inline f: T => U)(
      implicit replaceType: TypeInfo[U], inline pos: MethodPosition): Query[T] = {
    QM.assertNotFinal[T]
    QueryOps[T](this).replace[U](QM.clientLambda1[T, U](f))(replaceType, pos)
  }

  /**
   * Same as replace operator
   */
  final inline def replaceValue[U >: T](repVal: U)(
      implicit replaceType: TypeInfo[U], inline pos: MethodPosition): Query[T] = {
    QM.assertNotFinal[T]
    QueryOps[T](this).replaceValue[U](repVal)(replaceType, pos)
  }

  /**
   * Same as TabularBase sortBy
   */
  final inline def sortBy[U](inline f: T => U)(
      implicit ordering: Ordering[U], sortType: TypeInfo[U], inline pos: MethodPosition): Query[T] =
    QueryOps[T](this).sortBy[U](QM.lambda1[T, U](f))(ordering, sortType, pos)

  /**
   * Returns the aggregate value of a sequence of T according to given aggregator
   */
  final inline def aggregate[U >: T](aggregator: Aggregator[U]): aggregator.Result =
    QueryOps[T](this).aggregate[U](aggregator)

  /**
   * Invokes a projection function on each element and returns the aggregate resulting value according to given
   * aggregator
   */
  final inline def aggregate[U](inline f: T => U)(aggregator: Aggregator[U])(
      implicit aggregateType: TypeInfo[U]): aggregator.Result =
    QueryOps[T](this).aggregate[U](QM.lambda1[T, U](f), aggregator)(aggregateType)

  final inline def reduce[U >: T](inline op: (U, U) => U): U =
    QueryOps[T](this).reduce[U](QM.clientLambda2[U, U, U](op))

  final inline def foldLeft[U](z: U)(inline op: (U, T) => U): U =
    QueryOps[T](this).foldLeft[U](z)(QM.clientLambda2[U, T, U](op))

  final inline def sum[U](inline f: T => U)(implicit sum: Sum[U]): U =
    QueryOps[T](this).sum[U](QM.lambda1[T, U](f))(sum)

  /**
   * Computes the average of a sequence of T values
   */
  final inline def average[U >: T](implicit avg: Avg[U]): avg.Result = QueryOps[T](this).average[U](using avg)

  /**
   * Computes the average of a sequence of T values that is obtained by invoking a projection function on each element
   * of the input sequence
   */
  final inline def average[U](inline f: T => U)(implicit avg: Avg[U]): avg.Result =
    QueryOps[T](this).average[U](QM.lambda1[T, U](f))(avg)

  /**
   * Compute the variance of a sequence of T values (implicit value defaults to sample variance)
   */
  final inline def variance[U >: T](implicit v: Variance[U]): v.Result = QueryOps[T](this).variance[U](using v)

  final inline def variance[U](inline f: T => U)(implicit v: Variance[U]): v.Result =
    QueryOps[T](this).variance[U](QM.lambda1[T, U](f))(v)

  /**
   * Compute the standard deviation of a sequence of T values (implicit value defaults to sample stddev)
   */
  final inline def stddev[U >: T](implicit stdDev: StandardDeviation[U]): stdDev.Result =
    QueryOps[T](this).stddev[U](using stdDev)

  final inline def stddev[U](inline f: T => U)(implicit stdDev: StandardDeviation[U]): stdDev.Result =
    QueryOps[T](this).stddev[U](QM.lambda1[T, U](f))(stdDev)

  /**
   * Correlation coefficient (default to use PearsonsCorrelation)
   */
  final inline def corr(inline x: T => Double, inline y: T => Double)(implicit cor: Correlation[Double]): Double =
    QueryOps[T](this).corr(QM.lambda1[T, Double](x), QM.lambda1[T, Double](y))(cor)

  /**
   * Invokes a projection function on each element and returns the minimum resulting value
   */
  final inline def min[U](inline f: T => U)(implicit min: Min[U]): U =
    QueryOps[T](this).min[U](QM.lambda1[T, U](f))(min)

  /**
   * Invokes a projection function on each element and returns the maximum resulting value
   */
  final inline def max[U](inline f: T => U)(implicit max: Max[U]): U =
    QueryOps[T](this).max[U](QM.lambda1[T, U](f))(max)

  /**
   * Returns a Long that represents the number of elements in a sequence that satisfy a condition
   */
  final inline def count(inline f: T => Boolean): Long = QueryOps[T](this).count(QM.lambda1[T, Boolean](f))

  /**
   * return PivotQuery and do pivot calculation later on this pivot query
   */
  final transparent inline def pivotOn[U](inline pivotOnLambda: T => U): Any =
    ${ PivotTableMacros.pivotOn[T, U]('this, 'pivotOnLambda) }

  final transparent inline def pivotOnTyped[PivotOnType >: T]: Any =
    ${ PivotTableMacros.pivotOnTyped[T, PivotOnType]('this) }
}

private[platform] trait JoinQueryMacroMethods[+L, +R] { self: JoinQuery[L, R] =>
  inline def on(inline f: (L, R) => Boolean): JoinQuery[L, R] = ${ QM.on[L, R]('this, 'f) }

  inline def onNatural: NaturalJoinQuery[L, R] = {
    QM.assertNotFinal[L]
    QM.assertNotFinal[R]
    JoinQueryOps[L, R](this).onNatural
  }

  /**
   * since L is covariant, we cannot put R => L in withLeftDefault's input parameter. It makes sense to outer join, if
   * it is right outer join [A1, B1] which A1 derives from A, B1 derives from B, while left default lambda is A1 => B2
   * (B2 derives B), some output will be [A1, B2] which is incorrect. But it could be [A1, B].
   */
  inline def withLeftDefault[B >: L](inline f: R => B)(
      implicit b: TypeInfo[B], inline pos: MethodPosition): JoinQuery[B, R] =
    JoinQueryOps[L, R](this).withLeftDefault[B](QM.lambda1[R, B](f))(b, pos)

  inline def withRightDefault[B >: R](inline f: L => B)(
      implicit b: TypeInfo[B], inline pos: MethodPosition): JoinQuery[L, B] =
    JoinQueryOps[L, R](this).withRightDefault[B](QM.lambda1[L, B](f))(b, pos)
}

private[platform] trait NaturalJoinQueryMacroMethods[+L, +R] { self: NaturalJoinQuery[L, R] =>
  inline def withLeftDefault[B >: L](inline f: R => B)(
      implicit b: TypeInfo[B], inline pos: MethodPosition): NaturalJoinQuery[B, R] = {
    QM.assertNotFinal[B]
    QM.assertNotFinal[R]
    NaturalJoinQueryOps[L, R](this).withLeftDefaultNatural[B](QM.lambda1[R, B](f))(b, pos)
  }

  inline def withRightDefault[B >: R](inline f: L => B)(
      implicit b: TypeInfo[B], inline pos: MethodPosition): NaturalJoinQuery[L, B] = {
    QM.assertNotFinal[B]
    QM.assertNotFinal[L]
    NaturalJoinQueryOps[L, R](this).withRightDefaultNatural[B](QM.lambda1[L, B](f))(b, pos)
  }
}

private[platform] trait GroupQueryMacroMethods[+T, +U] { self: GroupQuery[T, U] =>
  /**
   * Transforms this group relation by applying 'f' to every value.
   */
  final inline def mapValues[S](inline f: U => S)(
      implicit resultType: TypeInfo[S], inline pos: MethodPosition): GroupQuery[T, S] =
    GroupQueryOps[T, U](this).mapValues[S](QM.rowLambda1[U, S](f))(resultType, pos)
}
