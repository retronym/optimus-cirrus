package probe
import dotty.tools.dotc.*
import core.Contexts.*
import sbt.interfaces.IncrementalCallback
/** Prints the class APIs that Zinc is given. args: compiler options and one source. */
object Api extends Driver:
  private class Callback extends IncrementalCallback:
    override def enabled = true
    override def api(source: util.SourceFile, cls: xsbti.api.ClassLike): Unit =
      println(sbt.DefaultShowAPI(cls))
  override def initCtx: Context = super.initCtx.fresh.setIncCallback(new Callback)
