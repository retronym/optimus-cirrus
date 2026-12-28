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
import optimus.graph.OGTrace

import java.time.Duration

private[platform] trait AdvancedUtilsInlined {
  /**
   * Returns result and the time it took to execute. Async friendly
   */
  inline def timed[T](inline f: T): (Long, T) = {
    val startTime = OGTrace.nanoTime()
    val result = f
    AdvancedUtils.timedValueSink(startTime, result)
  }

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
  inline def traceLatency[T](log: Logger, inline action: String)(inline f: T): T = {
    val r = timed(f)
    AdvancedUtils.doLog(log, r._1, action, 50_000_000L, 100_000_000L)
    r._2
  }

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
  inline def traceLatency[T](
      log: Logger,
      inline action: String,
      inline infoThreshold: Duration,
      inline warnThreshold: Duration)(inline f: T): T = {
    val r = timed(f)
    AdvancedUtils.doLog(log, r._1, action, infoThreshold.toNanos, warnThreshold.toNanos)
    r._2
  }
}
