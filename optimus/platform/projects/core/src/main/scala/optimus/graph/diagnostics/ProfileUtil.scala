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
package optimus.graph.diagnostics

import optimus.graph.diagnostics.gridprofiler.ProfilerResult

object ProfileUtil extends ProfileUtilInlined {
  def prettyPrintCustomCounters(result: ProfilerResult[_], separator: String = "\n"): String = {
    val counters = result.flat.customCounters

    if (counters.nonEmpty) {
      counters.toList
        .sortBy { case (k, v) => k.toString }
        .map {
          case (k, v: Long) => f"$k = $v%,d"
          case (k, v: Int)  => f"$k = $v%,d"
          case (k, v)       => s"$k = $v"
        }
        .mkString(separator)
    } else "[No profiler custom counter data found; use '--profile-custom-metrics all' to enable]"
  }
}
