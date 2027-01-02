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
package optimus.platform.relational.pivot

import optimus.platform._
import optimus.platform.relational.tree.TypeInfo

import scala.language.experimental.macros

private[pivot] trait PivotTableMacroMethods[RemainingType, RowType <: DynamicObject, SrcType] {
  def addRowField[U](lambda: RemainingType => U): Any =
    macro PivotTableMacros.addRowField[SrcType, U, RowType, RemainingType]

  def addPivotField[U](lambda: RemainingType => U): Any =
    macro PivotTableMacros.addPivotField[SrcType, U, RowType, RemainingType]

  def addDataField(columnName: String, lambda: Query[SrcType] => Any): Any =
    macro PivotTableMacros.addDataField[SrcType, RowType, RemainingType]

  def groupOn[U](lambda: RemainingType => U): Any =
    macro PivotTableMacros
      .groupOn[
        SrcType,
        U,
        RowType,
        RemainingType
      ] // e.g. translate to addRowField, but can add more than one row field, just like pivotOn

  def map[U](lambda: Query[SrcType] => U)(implicit uType: TypeInfo[U]): Any =
    macro PivotTableMacros.pivotMap[SrcType, U, RowType, RemainingType]

  def groupOnTyped[GroupOnType >: SrcType]: Any =
    macro PivotTableMacros.groupOnTyped[SrcType, GroupOnType, RowType, RemainingType]
}
