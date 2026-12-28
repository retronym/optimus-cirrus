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
package optimus.platform.internal

import optimus.tools.scalacplugins.entity.reporter.OptimusAlarmType
import optimus.tools.scalacplugins.entity.reporter.OptimusMacroAlarm

import scala.quoted.*

/** Reports the errors and warnings of macros, by the numbers and texts that 2.13 uses. */
object OptimusReporter {
  def abort(alarm: OptimusMacroAlarm)(using Quotes): Nothing = quotes.reflect.report.errorAndAbort(alarm.toString)
  def abort(alarm: OptimusMacroAlarm, at: Expr[Any])(using Quotes): Nothing =
    quotes.reflect.report.errorAndAbort(alarm.toString, at)

  def abortAt(using q: Quotes)(alarm: OptimusMacroAlarm, pos: q.reflect.Position): Nothing =
    q.reflect.report.errorAndAbort(alarm.toString, pos)

  def alarm(alarm: OptimusMacroAlarm)(using q: Quotes): Unit =
    alarmAt(alarm, q.reflect.Position.ofMacroExpansion)

  def alarmAt(using q: Quotes)(alarm: OptimusMacroAlarm, pos: q.reflect.Position): Unit = {
    import q.reflect.*
    alarm.id.tpe match {
      case OptimusAlarmType.ERROR | OptimusAlarmType.ABORT => report.error(alarm.toString, pos)
      case OptimusAlarmType.WARNING                        => report.warning(alarm.toString, pos)
      case OptimusAlarmType.INFO                           => report.info(alarm.toString, pos)
      case _                                               =>
    }
  }
}
