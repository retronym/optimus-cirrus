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
package optimus.tools.scalacplugins.entity

import scala.tools.nsc.Properties
import scala.tools.nsc.plugins.PluginComponent

object PluginDataAccessFromReflection {
  // we have to access this reflectively as it is typically loaded in a different classloader
  // it is also essential that all of the passed types are simple types in the parent classloader
  // e.g. String, Int etc. Keep in step with trait PluginDataAccess below

  type PluginDataAccess = {
    def debugMessages: Boolean
    def silence(alarmId: Int): Boolean
  }
}
trait PluginDataAccess {
  val pluginData: PluginData
  def debugMessages: Boolean = pluginData.alarmConfig.debug
  def silence(alarmId: Int): Boolean = pluginData.alarmConfig.silence(alarmId)
}

object ScalaVersionData {
  val scalaVersion = Properties.versionNumberString
}

trait WithOptimusPhase extends PluginComponent with PluginDataAccess {
  val phaseInfo: OptimusPhaseInfo
  val phaseName: String = phaseInfo.phaseName
  val runsAfter = phaseInfo.runsAfter :: Nil
  override val runsBefore = phaseInfo.runsBefore :: Nil
  override val description: String = phaseInfo.description
}
