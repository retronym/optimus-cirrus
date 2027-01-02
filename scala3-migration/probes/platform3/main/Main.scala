package optimus.platform3test
import java.util.concurrent.{CountDownLatch, TimeUnit}
import java.util.concurrent.atomic.AtomicInteger
import optimus.graph.tracking._
import optimus.graph.tracking.handler.{HandlerResultEvaluator, HeadlessHandlerResultDelegate}
import optimus.platform._
import optimus.platform.util.ScenarioMap
import optimus.ui.HandlerResult

/** Drives the platform's ScenarioMap as a UI would: handlers run on a dependency tracker, and nodes are read again after each one. */
@entity class Screen(val map: ScenarioMap[Int, String]) {
  @node def three: Option[String] = { Main.reads.incrementAndGet(); map.get(3) }
  @node def keys: List[Int] = { Main.keyReads.incrementAndGet(); map.keySet.toList.sorted }
}
object Main {
  val reads, keyReads = new AtomicInteger
  def show(n: String)(v: => Any): Unit = println(s"### $n = ${try v catch { case t: Throwable => "THROWS " + t }}")

  @entersGraph def run(): Unit = {
    val tracker: DependencyTracker = DependencyTrackerRoot()
    def handle(r: => HandlerResult): Unit = {
      val done = new CountDownLatch(1); var failure: Option[Throwable] = None
      tracker.executeBatchUpdate(TestEventCause(), (u: DependencyTrackerBatchUpdater) =>
        HandlerResultEvaluator.evaluateAndApply(() => r, u, HeadlessHandlerResultDelegate, (t, _) => { failure = t.failed.toOption; done.countDown() }))
      if (!done.await(20, TimeUnit.SECONDS)) sys.error("handler did not finish")
      failure.foreach(throw _)
    }
    def read[T](f: => T): T = tracker.executeEvaluate(() => f)

    val parity = ScenarioMap.index((i: Int) => i % 2)
    val map = ScenarioMap.builder[Int, String].withIndex(parity).build
    val screen = Screen(map)
    def state = read((screen.three, screen.keys, map.materialize.toList.sorted))
    show("empty")(state)
    show("put")({ handle(map.updater.put(1, "a").put(3, "c").toHandlerResult); state })
    show("put another key")({ val b = reads.get; handle(map.updater.put(4, "d").toHandlerResult); (state, "reads of 3", reads.get - b) })
    show("update the key")({ val (b, k) = (reads.get, keyReads.get); handle(map.updater.put(3, "C").toHandlerResult); (state, "reads of 3", reads.get - b, "of keys", keyReads.get - k) })
    show("remove, then putAll")({ handle(map.updater.remove(1).putAll(Seq(5 -> "e", 6 -> "f")).toHandlerResult); state })
    show("index")(read(map.indexed(parity).keySet.toList.sorted.map(k => k -> map.indexed(parity).get(k).map(_.toList.sorted))))
    show("mapValues")(read(map.mapValues((s: String) => s * 2).get(5)))
    show("filterKeys")(read(map.filterKeys((k: Int) => k > 4).keySet.toList.sorted))
    show("groupBy")(read(map.groupBy((k: Int) => k > 4).keySet.toList.sorted))
    show("replace")({ handle(map.updater.replace(Map(3 -> "z")).toHandlerResult); state })
    show("clear")({ handle(map.updater.clear.toHandlerResult); state })
    show("two maps are separate")({ val other = ScenarioMap.uniqueInstance[Int, String]; handle(other.updater.put(9, "x").toHandlerResult); (read(other.keySet), read(map.keySet)) })
    show("maps in fields")({
      val p = Pair(1); handle(p.a.updater.put(1, "x").toHandlerResult)
      (read((p.a.keySet, p.b.keySet, Pair(1).a.keySet, Pair(2).a.keySet)), p.a == p.b, p.a == Pair(1).a, p.a == Pair(2).a) })
    tracker.dispose()
  }
  def main(a: Array[String]): Unit = { EvaluationContext.initializeWithoutRuntime(); run(); System.exit(0) }
}

/** The maps are told apart by the field that creates them. */
@entity class Pair(val n: Int) { val a: ScenarioMap[Int, String] = ScenarioMap(); val b: ScenarioMap[Int, String] = ScenarioMap() }
