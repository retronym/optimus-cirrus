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
import optimus.platform.relational.QM
import optimus.platform.relational.tree.TypeInfo

private[pivot] trait PivotTableMacroMethods[RemainingType, RowType <: DynamicObject, SrcType] { self: PivotTable[RemainingType, RowType, SrcType] =>
  transparent inline def addRowField[U](inline lambda: RemainingType => U): Any =
    ${ PivotTableMacros.addRowField[RemainingType, RowType, SrcType, U]('this, 'lambda) }

  transparent inline def addPivotField[U](inline lambda: RemainingType => U): Any =
    ${ PivotTableMacros.addPivotField[RemainingType, RowType, SrcType, U]('this, 'lambda) }

  inline def addDataField(columnName: String, inline lambda: Query[SrcType] => Any): PivotTable[RemainingType, RowType, SrcType] =
    addDataFieldList(Seq(DataField(columnName, QM.clientLambda1[Query[SrcType], Any](lambda))))

  transparent inline def groupOn[U](inline lambda: RemainingType => U): Any =
    ${ PivotTableMacros.groupOn[RemainingType, RowType, SrcType, U]('this, 'lambda) }

  inline def map[U](inline lambda: Query[SrcType] => U)(implicit inline uType: TypeInfo[U]): PivotTable[RemainingType, RowType, SrcType] =
    ${ PivotTableMacros.map[RemainingType, RowType, SrcType, U]('this, 'lambda) }

  transparent inline def groupOnTyped[GroupOnType >: SrcType]: Any =
    ${ PivotTableMacros.groupOnTyped[RemainingType, RowType, SrcType, GroupOnType]('this) }
}
