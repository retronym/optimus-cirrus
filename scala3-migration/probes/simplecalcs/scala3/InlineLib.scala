package scprobe

import optimus.platform.*
import scprobe.Api.*

object Runs { val count = new java.util.concurrent.atomic.AtomicInteger }

@entity class Priv(@node(tweak = true) val x: Int) {
  @node private def hidden(i: Int): Int = { Runs.count.incrementAndGet(); i * 100 + x }
  @node private def met(tag: String, i: Int): Int = if (Meeting.meet(tag)) 1 else 0
  inline def direct(i: Int): Int = this.hidden(i)
  inline def onAnother(o: Priv, i: Int): Int = o.hidden(i)
  inline def pair(tag: String): Int = met(tag, 1) + met(tag, 2)
}
object Priv { def fromCompanion(p: Priv, i: Int): Int = p.hidden(i) }

object Meeting {
  private val latches = new java.util.concurrent.ConcurrentHashMap[String, java.util.concurrent.CountDownLatch]
  /** True if two callers were inside at once, so sequential calls return false. */
  def meet(tag: String): Boolean = {
    val l = latches.computeIfAbsent(tag, _ => new java.util.concurrent.CountDownLatch(2))
    l.countDown()
    l.await(2, java.util.concurrent.TimeUnit.SECONDS)
  }
}
