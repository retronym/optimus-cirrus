package loomprobe

/** Not serializable, so Scala 3 compiles lambdas for it to plain LambdaMetafactory.metafactory. */
trait Sam { def run(k: Int): Int }

/** Opens when `expected` callers have arrived, so it stays shut unless that many run at once. */
class Barrier(expected: Int) {
  val promise: optimus.graph.NodePromise[Int] = optimus.graph.NodePromise[Int]()
  private val count = new java.util.concurrent.atomic.AtomicInteger
  private val latch = new java.util.concurrent.CountDownLatch(expected)
  def arrive(): Unit = if (count.incrementAndGet() == expected) promise.complete(scala.util.Success(1))
  /** Blocks the thread itself, and reports whether it is virtual. */
  def block(): Int = { latch.countDown(); latch.await(20, java.util.concurrent.TimeUnit.SECONDS); if (Thread.currentThread.isVirtual) 1 else 0 }
}

object Gap {
  val threads = new Barrier(3)
  /** More than the scheduler's limit on platform threads, where that limit is off. */
  val stacks: Int = if (optimus.graph.Settings.useVirtualThreads) 40 else 10
  val syncStacks = new Barrier(stacks)
  def sync(f: () => Int): Int = f()
  def roundTrip[T](t: T): T = {
    val out = new java.io.ByteArrayOutputStream
    val oos = new java.io.ObjectOutputStream(out); oos.writeObject(t); oos.close()
    new java.io.ObjectInputStream(new java.io.ByteArrayInputStream(out.toByteArray)).readObject().asInstanceOf[T]
  }
  def kind(f: AnyRef): String = f match {
    case l: optimus.graph.loom.LNodeFunction[_] => "node function"
    case _                                      => "plain lambda"
  }
}
