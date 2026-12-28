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
package optimus.breadcrumbs

import scala.quoted.*

trait BreadcrumbRegistration {
  inline def withRegistration[T](inline interestedIn: ChainedID)(inline block: T): T =
    Breadcrumbs.registerInterest(interestedIn, BreadcrumbRegistrationMacro.trackingNodeID).deregister(block)
  inline def withRootRegistration[T](inline block: T): T =
    Breadcrumbs.registerInterest(BreadcrumbRegistrationMacro.trackingNodeID).deregister(block)
}

object BreadcrumbRegistration extends BreadcrumbRegistration

object BreadcrumbRegistrationMacro {
  inline def trackingNodeID: ChainedID = ${ trackingNodeIDImpl }

  // EvaluationContext is in core, which depends on this module, so the names can only be looked up at the call site
  def trackingNodeIDImpl(using q: Quotes): Expr[ChainedID] = {
    import q.reflect.*
    val stack = Select.unique(Ref(Symbol.requiredModule("optimus.platform.EvaluationContext")), "scenarioStack")
    Select.unique(stack, "getTrackingNodeID").asExprOf[ChainedID]
  }
}
