package probe

import dotty.tools.dotc.*
import core.Contexts.*
import util.SrcPos
import optimus.tools.scalacplugins.entity.reporter.*

/** Reports the errors and warnings of the 2.13 plugin, by the same numbers and texts. */
object Alarms:
  def alarm(a: OptimusPluginAlarm, pos: SrcPos)(using Context): Unit = a.id.tpe match
    case OptimusAlarmType.ERROR | OptimusAlarmType.ABORT => report.error(a.toString, pos)
    case OptimusAlarmType.WARNING => report.warning(a.toString, pos)
    case _ => ()
