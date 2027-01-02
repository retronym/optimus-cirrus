package bench

import optimus.graph.PropertyNode
import optimus.graph.NodeBatcherSchedulerPlugin
import optimus.platform._
import optimus.platform.annotations._

object Api extends optimus.core.CoreAPI
import Api._

/** Answers all requests that are waiting at once, as the DAL does. A caller has to wait. */
class Doubler extends NodeBatcherSchedulerPlugin[Int, PropertyNode[Int]] {
  override def run(inputs: Seq[PropertyNode[Int]]): Seq[Int] = inputs.map(_.args.apply(0).asInstanceOf[Int] * 2)
}

/** Each run gets its own seed, so that nothing is found in the cache unless a case is about the cache. */
@entity class Grid(val seed: Int) {
  @node def paths(x: Int, y: Int): Int = if (x == 0 || y == 0) seed & 1 else paths(x - 1, y) + paths(x, y - 1)
  @node def item(i: Int): Int = Work.spin(seed + i)
  @node def tree(depth: Int, id: Int): Int =
    if (depth == 0) Work.spin(id) else (0 until 4).toVector.apar.map(i => tree(depth - 1, id * 4 + i)).sum
  @node def twoRequests(i: Int): Int = Nodes.request(Nodes.request(seed + i))
}

object Work { def mix(a: Int, b: Int): Int = a * 31 + (b ^ (b >>> 7)); def spin(n: Int): Int = { var h = n; var i = 0; while (i < 200) { h = h * 31 + (h >>> 7); i += 1 }; h } }

@entity object Nodes {
  @node(tweak = true) def rate: Int = 3
  @node(tweak = true) def scaled(i: Int): Int = i * rate
  @node def small(i: Int): Int = Work.spin(i)
  @scenarioIndependent @node def request(i: Int): Int = Work.spin(i)
  @async def next(i: Int): Int = i + 1
  @async def calls(depth: Int, id: Int): Int = if (depth == 0) id ^ (id >>> 3) else Work.mix(calls(depth - 1, id * 2), calls(depth - 1, id * 2 + 1))
  @async def hits(n: Int): Int = { var s = 0; var i = 0; while (i < n) { s += small(i & 15); i += 1 }; s }
  @async def fold(n: Int): Int = (0 until n).toVector.aseq.foldLeft(0)((a, x) => next(a) + x)
}

object Runs {
  def setup(): Unit = Nodes.request_info.setPlugin(new Doubler)
  private def items(n: Int) = (0 until n).toVector

  @entersGraph def cacheHits(): Int = Nodes.hits(1000)
  @entersGraph def asyncCalls(seed: Int): Int = Nodes.calls(11, seed)
  @entersGraph def cachedPaths(seed: Int): Int = Grid(seed).paths(40, 40)
  @entersGraph def sequentialFold(): Int = Nodes.fold(1000)
  @entersGraph def tweaks(): Int = { var s = 0; var i = 0; while (i < 100) { val k = i; s += `given`(Nodes.rate := k)(Nodes.scaled(k)); i += 1 }; s }
  @entersGraph def parallelMap(seed: Int): Int = { val g = Grid(seed); items(2000).apar.map(i => g.item(i)).sum }
  @entersGraph def parallelTree(seed: Int): Int = Grid(seed).tree(5, seed)
  @entersGraph def requests(seed: Int): Int = { val g = Grid(seed); items(500).apar.map(i => g.twoRequests(i)).sum }

  /** No nodes: collections and closures only, to separate the compiler and library from the graph. */
  def noNodes(seed: Int): Int = items(2000).map(i => (i + seed, i)).filter(_._1 % 3 != 0).groupBy(_._2 % 16).map { case (k, v) => k + v.map(_._1).sum }.sum
}
