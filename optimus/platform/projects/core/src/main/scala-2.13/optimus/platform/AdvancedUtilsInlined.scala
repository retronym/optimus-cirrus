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

import msjava.slf4jutils.scalalog.Logger
import optimus.utils.AdvancedUtilsMacros

import java.time.Duration
import scala.language.experimental.macros

private[platform] trait AdvancedUtilsInlined {
  /**
   * Returns result and the time it took to execute. Async friendly
   */
  final def timed[T](f: T): (Long, T) = macro AdvancedUtilsMacros.timedImpl

  /**
   * Returns result and logs the time it took to execute with default thresholds.
   *
   * WARNING: This method may not work correctly if the provided function `f` is not exception-safe.
   * If an exception occurs during execution of `f`, the timing measurement may be incomplete or inaccurate.
   *
   * @param log The logger to use for output
   * @param action A description of the action being timed (will be used in log message)
   * @param f The function to time
   * @return The result of executing function f
   */
  def traceLatency[T](log: Logger, action: => String)(f: => T): T =
    macro AdvancedUtilsMacros.traceLatencyWithDefaultingArgsImpl

  /**
   * Returns result and logs the time it took to execute with appropriate log level based on thresholds.
   *
   * WARNING: This method may not work correctly if the provided function `f` is not exception-safe.
   * If an exception occurs during execution of `f`, the timing measurement may be incomplete or inaccurate.
   *
   * @param log The logger to use for output
   * @param action A description of the action being timed (will be used in log message)
   * @param infoThreshold Duration threshold above which to log at INFO level
   * @param warnThreshold Duration threshold above which to log at WARN level
   * @param f The function to time
   * @return The result of executing function f
   */
  def traceLatency[T](log: Logger, action: => String, infoThreshold: Duration, warnThreshold: Duration)(f: => T): T =
    macro AdvancedUtilsMacros.traceLatencyWithDurationImpl
}
