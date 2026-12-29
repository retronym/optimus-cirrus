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

import java.util.regex.Pattern

/**
 * Constructs and deconstructs the special human readable messages about slow compilation. NOTE: this is used by the
 * compiler plugins and by OBT. If you change the format, the special treatment of these messages in OBT will stop
 * working until the next OBT release.
 */
object SlowCompilationMessage {
  val MsgStart = "[SLOW COMPILATION] "
  private val MsgMiddle = " took "
  private val MsgEnd = " seconds to typecheck"
  private val Regex = (s"${Pattern.quote(MsgStart)}(.*)$MsgMiddle([0-9]+\\.?[0-9]*)$MsgEnd").r

  def apply(symbolName: String, durationInSeconds: Double): String =
    apply(symbolName, f"$durationInSeconds%.2f")

  def apply(symbolName: String, durationInSecondsStr: String): String =
    s"$MsgStart$symbolName$MsgMiddle$durationInSecondsStr$MsgEnd"

  def unapply(msg: String): Option[(String, Double)] = {
    // quick check first
    if (msg.startsWith(MsgStart)) {
      msg match {
        case Regex(symbolName, durationInSeconds) => Some((symbolName, durationInSeconds.toDouble))
        case _                                    => None
      }
    } else None
  }
}
