package loomprobe

import optimus.graph.NodePromise

/** The platform package object normally exposes this API; platform itself is not built here. */
object Api extends optimus.core.CoreAPI

/** Every arrival but the last waits; the waits finish only if the scheduler runs them concurrently. */
object Gate {
  val expected = 3
  lazy val promise: NodePromise[Int] = NodePromise[Int]()
  private var arrived = 0
  def arrive(): Unit = synchronized { arrived += 1; if (arrived == expected) promise.complete(scala.util.Success(100)) }

  private val latches = new java.util.concurrent.ConcurrentHashMap[String, java.util.concurrent.CountDownLatch]

  /** True if two callers were inside at once, so sequential calls return false. */
  def meet(tag: String): Boolean = {
    val l = latches.computeIfAbsent(tag, _ => new java.util.concurrent.CountDownLatch(2))
    l.countDown()
    l.await(2, java.util.concurrent.TimeUnit.SECONDS)
  }
}
