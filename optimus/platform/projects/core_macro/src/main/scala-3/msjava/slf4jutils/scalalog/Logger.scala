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
package msjava.slf4jutils.scalalog

import ch.qos.logback.core.AppenderBase
import ch.qos.logback.classic.spi.ILoggingEvent
import org.slf4j.{Marker, Logger => SLF4JLogger}
import scala.quoted.*

trait Intercept {
  def enable: Boolean
  def capture(msg: String): Unit
}

class Logger(val javaLogger: SLF4JLogger, trace: Option[Intercept] = None) {
  require(javaLogger != null, "javaLogger cannot be null")
  def getName = javaLogger.getName

  def overrideEnable: Boolean = trace.exists(_.enable)
  for (intercept <- trace) {
    javaLogger match {
      case logger: ch.qos.logback.classic.Logger =>
        val appender = new AppenderBase[ILoggingEvent] {
          override def append(eventObject: ILoggingEvent): Unit = intercept.capture(eventObject.getFormattedMessage)
          override def doAppend(eventObject: ILoggingEvent): Unit = append(eventObject)
        }
        logger.addAppender(appender)
    }
  }

  def isErrorEnabled() = javaLogger.isErrorEnabled
  inline def error(inline msg: String): Unit =
    inline if (LoggerMacros.isLiteral(msg)) javaLogger.error(msg)
    else if (overrideEnable || javaLogger.isErrorEnabled) javaLogger.error(msg)
  inline def error(inline formatString: String, inline throwable: Throwable): Unit =
    inline if (LoggerMacros.isLiteral(formatString)) javaLogger.error(formatString, throwable)
    else if (overrideEnable || javaLogger.isErrorEnabled) javaLogger.error(formatString, throwable)
  inline def error(inline formatString: String, inline interpolates: Any*): Unit =
    if (overrideEnable || javaLogger.isErrorEnabled) javaLogger.error(formatString, LoggerMacros.boxed(interpolates*)*)
  inline def error(inline marker: Marker, inline msg: String): Unit =
    if (overrideEnable || javaLogger.isErrorEnabled(marker)) javaLogger.error(marker, msg)
  inline def error(inline marker: Marker, inline formatString: String, inline throwable: Throwable): Unit =
    if (overrideEnable || javaLogger.isErrorEnabled(marker)) javaLogger.error(marker, formatString, throwable)
  inline def error(inline marker: Marker, inline formatString: String, inline interpolates: Any*): Unit =
    if (overrideEnable || javaLogger.isErrorEnabled(marker))
      javaLogger.error(marker, formatString, LoggerMacros.boxed(interpolates*)*)

  def isWarnEnabled() = javaLogger.isWarnEnabled
  inline def warn(inline msg: String): Unit =
    inline if (LoggerMacros.isLiteral(msg)) javaLogger.warn(msg)
    else if (overrideEnable || javaLogger.isWarnEnabled) javaLogger.warn(msg)
  inline def warn(inline formatString: String, inline throwable: Throwable): Unit =
    inline if (LoggerMacros.isLiteral(formatString)) javaLogger.warn(formatString, throwable)
    else if (overrideEnable || javaLogger.isWarnEnabled) javaLogger.warn(formatString, throwable)
  inline def warn(inline formatString: String, inline interpolates: Any*): Unit =
    if (overrideEnable || javaLogger.isWarnEnabled) javaLogger.warn(formatString, LoggerMacros.boxed(interpolates*)*)
  inline def warn(inline marker: Marker, inline msg: String): Unit =
    if (overrideEnable || javaLogger.isWarnEnabled(marker)) javaLogger.warn(marker, msg)
  inline def warn(inline marker: Marker, inline formatString: String, inline throwable: Throwable): Unit =
    if (overrideEnable || javaLogger.isWarnEnabled(marker)) javaLogger.warn(marker, formatString, throwable)
  inline def warn(inline marker: Marker, inline formatString: String, inline interpolates: Any*): Unit =
    if (overrideEnable || javaLogger.isWarnEnabled(marker))
      javaLogger.warn(marker, formatString, LoggerMacros.boxed(interpolates*)*)

  def isInfoEnabled() = javaLogger.isInfoEnabled
  inline def info(inline msg: String): Unit =
    inline if (LoggerMacros.isLiteral(msg)) javaLogger.info(msg)
    else if (overrideEnable || javaLogger.isInfoEnabled) javaLogger.info(msg)
  inline def info(inline formatString: String, inline throwable: Throwable): Unit =
    inline if (LoggerMacros.isLiteral(formatString)) javaLogger.info(formatString, throwable)
    else if (overrideEnable || javaLogger.isInfoEnabled) javaLogger.info(formatString, throwable)
  inline def info(inline formatString: String, inline interpolates: Any*): Unit =
    if (overrideEnable || javaLogger.isInfoEnabled) javaLogger.info(formatString, LoggerMacros.boxed(interpolates*)*)
  inline def info(inline marker: Marker, inline msg: String): Unit =
    if (overrideEnable || javaLogger.isInfoEnabled(marker)) javaLogger.info(marker, msg)
  inline def info(inline marker: Marker, inline formatString: String, inline throwable: Throwable): Unit =
    if (overrideEnable || javaLogger.isInfoEnabled(marker)) javaLogger.info(marker, formatString, throwable)
  inline def info(inline marker: Marker, inline formatString: String, inline interpolates: Any*): Unit =
    if (overrideEnable || javaLogger.isInfoEnabled(marker))
      javaLogger.info(marker, formatString, LoggerMacros.boxed(interpolates*)*)

  def isDebugEnabled() = javaLogger.isDebugEnabled
  inline def debug(inline msg: String): Unit =
    inline if (LoggerMacros.isLiteral(msg)) javaLogger.debug(msg)
    else if (overrideEnable || javaLogger.isDebugEnabled) javaLogger.debug(msg)
  inline def debug(inline formatString: String, inline throwable: Throwable): Unit =
    inline if (LoggerMacros.isLiteral(formatString)) javaLogger.debug(formatString, throwable)
    else if (overrideEnable || javaLogger.isDebugEnabled) javaLogger.debug(formatString, throwable)
  inline def debug(inline formatString: String, inline interpolates: Any*): Unit =
    if (overrideEnable || javaLogger.isDebugEnabled) javaLogger.debug(formatString, LoggerMacros.boxed(interpolates*)*)
  inline def debug(inline marker: Marker, inline msg: String): Unit =
    if (overrideEnable || javaLogger.isDebugEnabled(marker)) javaLogger.debug(marker, msg)
  inline def debug(inline marker: Marker, inline formatString: String, inline throwable: Throwable): Unit =
    if (overrideEnable || javaLogger.isDebugEnabled(marker)) javaLogger.debug(marker, formatString, throwable)
  inline def debug(inline marker: Marker, inline formatString: String, inline interpolates: Any*): Unit =
    if (overrideEnable || javaLogger.isDebugEnabled(marker))
      javaLogger.debug(marker, formatString, LoggerMacros.boxed(interpolates*)*)

  def isTraceEnabled() = javaLogger.isTraceEnabled
  inline def trace(inline msg: String): Unit =
    inline if (LoggerMacros.isLiteral(msg)) javaLogger.trace(msg)
    else if (overrideEnable || javaLogger.isTraceEnabled) javaLogger.trace(msg)
  inline def trace(inline formatString: String, inline throwable: Throwable): Unit =
    inline if (LoggerMacros.isLiteral(formatString)) javaLogger.trace(formatString, throwable)
    else if (overrideEnable || javaLogger.isTraceEnabled) javaLogger.trace(formatString, throwable)
  inline def trace(inline formatString: String, inline interpolates: Any*): Unit =
    if (overrideEnable || javaLogger.isTraceEnabled) javaLogger.trace(formatString, LoggerMacros.boxed(interpolates*)*)
  inline def trace(inline marker: Marker, inline msg: String): Unit =
    if (overrideEnable || javaLogger.isTraceEnabled(marker)) javaLogger.trace(marker, msg)
  inline def trace(inline marker: Marker, inline formatString: String, inline throwable: Throwable): Unit =
    if (overrideEnable || javaLogger.isTraceEnabled(marker)) javaLogger.trace(marker, formatString, throwable)
  inline def trace(inline marker: Marker, inline formatString: String, inline interpolates: Any*): Unit =
    if (overrideEnable || javaLogger.isTraceEnabled(marker))
      javaLogger.trace(marker, formatString, LoggerMacros.boxed(interpolates*)*)
}

object LoggerMacros {
  def boxed(xs: Any*): Seq[AnyRef] = xs.map(_.asInstanceOf[AnyRef])
  transparent inline def isLiteral(inline s: String): Boolean = ${ isLiteralImpl('s) }
  def isLiteralImpl(s: Expr[String])(using Quotes): Expr[Boolean] = {
    import quotes.reflect.*
    def lit(t: Term): Boolean = t match {
      case Literal(_)         => true
      case Inlined(_, Nil, x) => lit(x)
      case _                  => false
    }
    Expr(lit(s.asTerm))
  }
}
