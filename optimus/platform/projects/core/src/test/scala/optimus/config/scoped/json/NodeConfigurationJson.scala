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
package optimus.config.scoped.json

import optimus.config.scoped.json.JsonScopedConfiguration.NodeConfiguration
import optimus.graph.PropertyInfo

object NodeConfigurationJson {

  /** The name that a scoped configuration file uses for a node. */
  def nodeName(property: PropertyInfo[_]): String = {
    val mapper = JsonScopedConfiguration.objectMapper
    val json = mapper.writeValueAsString(NodeConfiguration(property, pluginName = ""))
    mapper.readTree(json).get("nodeTaskInfo").textValue
  }
}
