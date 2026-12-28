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

import optimus.graph.diagnostics.gridprofiler.GridProfiler
import optimus.graph.diagnostics.gridprofiler.ProfilerResult
import optimus.platform.AdvancedUtils

private[diagnostics] trait ProfileUtilInlined {
  /**
   * enters a new unique profiler scope, records the duration and call count of the enclosed block as a custom counter
   * with name profileKeyPrefix, and returns the profiler result
   */
  inline def profileTimeAndCount[T](key: String)(inline block: T): ProfilerResult[T] =
    GridProfiler.profiled(scope = java.util.UUID.randomUUID().toString) { recordTimeAndCount(key)(block) }

  /**
   * records the duration and call count of the enclosed block as a custom counter with name profileKeyPrefix (does not
   * enter a new profiler scope)
   */
  inline def recordTimeAndCount[T](key: String)(inline block: T): T = {
    val r = AdvancedUtils.timed(block)
    GridProfiler.recordCustomCounter(key, GridProfiler.TimeAndCount(r._1, 1))
    r._2
  }
}
