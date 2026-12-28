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

trait BreadcrumbRegistration {
  import scala.reflect.macros.blackbox.Context
  import scala.language.experimental.macros
  def withRegistration[T](interestedIn: ChainedID)(block: T): T = macro BreadcrumbRegistration.withRegistrationImpl[T]
  def withRootRegistration[T](block: T): T = macro BreadcrumbRegistration.withRootRegistrationImpl[T]
}

object BreadcrumbRegistration extends BreadcrumbRegistration {
  import scala.reflect.macros.blackbox.Context
  import scala.language.experimental.macros

  def withRegistrationImpl[T: c.WeakTypeTag](c: Context)(interestedIn: c.Expr[ChainedID])(
      block: c.Expr[T]): c.Expr[T] = {
    import c.universe._
    val reg = c.internal.reificationSupport.freshTermName("reg")
    val ret = q"""{
       val $reg = _root_.optimus.breadcrumbs.Breadcrumbs.registerInterest($interestedIn, _root_.optimus.platform.EvaluationContext.scenarioStack.getTrackingNodeID)
       ${reg}.deregister($block)
    }"""
    c.Expr[T](ret)
  }

  def withRootRegistrationImpl[T: c.WeakTypeTag](c: Context)(block: c.Expr[T]): c.Expr[T] = {
    import c.universe._
    val reg = c.internal.reificationSupport.freshTermName("reg")
    val ret = q"""{
       val $reg = _root_.optimus.breadcrumbs.Breadcrumbs.registerInterest(_root_.optimus.platform.EvaluationContext.scenarioStack.getTrackingNodeID)
       ${reg}.deregister($block)
    }"""
    c.Expr[T](ret)
  }
}
