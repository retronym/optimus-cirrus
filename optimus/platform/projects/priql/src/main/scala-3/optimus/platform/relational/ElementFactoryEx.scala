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
package optimus.platform.relational
import optimus.platform.relational.tree._
object AbstractLambdaReifier {
  private[optimus] val ReifiedTarget = "REIFIED_TARGET"
  private[optimus] val OverloadSignature = "OVERLOAD_SIGNATURE"
}
object ElementFactoryEx {
  def andAlso(left: RelationElement, right: => RelationElement): RelationElement = {
    left match {
      case ConstValueElement(v: Boolean, _) =>
        if (!v) left else right
      case ConstValueElement(a: AsyncValueHolder[Boolean @unchecked], _) =>
        if (!a.evaluateSync) ElementFactory.constant(false, TypeInfo.BOOLEAN) else right
      case _ =>
        right match {
          case r @ ConstValueElement(v: Boolean, _) =>
            if (!v) r else left
          case ConstValueElement(a: AsyncValueHolder[Boolean @unchecked], _) =>
            if (!a.evaluateSync) ElementFactory.constant(false, TypeInfo.BOOLEAN) else left
          case r => ElementFactory.andAlso(left, r)
        }
    }
  }

  def orElse(left: RelationElement, right: => RelationElement): RelationElement = {
    left match {
      case ConstValueElement(v: Boolean, _) =>
        if (v) left else right
      case ConstValueElement(a: AsyncValueHolder[Boolean @unchecked], _) =>
        if (a.evaluateSync) ElementFactory.constant(true, TypeInfo.BOOLEAN) else right
      case _ =>
        right match {
          case r @ ConstValueElement(v: Boolean, _) =>
            if (v) r else left
          case ConstValueElement(a: AsyncValueHolder[Boolean @unchecked], _) =>
            if (a.evaluateSync) ElementFactory.constant(true, TypeInfo.BOOLEAN) else left
          case r => ElementFactory.orElse(left, r)
        }
    }
  }
}
