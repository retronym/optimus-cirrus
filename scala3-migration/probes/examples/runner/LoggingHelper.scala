package optimus.platform.util

/** Every app sets up its loggers with this, and the public export can't compile the original. */
private[optimus] object LoggingHelper {
  def syncLoggers: Seq[ch.qos.logback.classic.Logger] = Nil
  def mangleLoggerNames(): Unit = ()
}
