package loomprobe

import loomprobe.Api.*
import optimus.entity.{ClassEntityInfo, EntityInfo}
import optimus.graph.{AsyncNodeTaskInfo, Node, NodeFuture, NodeKey, PropertyInfo0, PropertyInfo1, PropertyInfo2, TwkPropertyInfo0, TwkPropertyInfo1}
import optimus.platform.*
import optimus.platform.PluginHelpers.toNode
import optimus.platform.annotations.{nodeLift, nodeLiftByName, nodeSync, nodeSyncLift}
import optimus.platform.storable.{Entity, EntityCompanionBase, EntityImpl}

// What a Scala 3 plugin would emit for ref/Gaps.scala, written by hand.
@loom(
  nodes = Array("loomprobe/Api$", "given", "loomprobe/Gaps", "lift", "other", "rate", "scaled", "usesRate", "usesScaled", "usesVals", "x", "y", "optimus/graph/NodePromise", "await", "optimus/platform/asyncPar", "map"),
  lambdas = Array(
    "tweakAll$$anonfun$1", "tweakAll$$anonfun$2", "tweakArg$$anonfun$1", "tweakByName$$anonfun$1", "tweakByName$$anonfun$2", "tweakByName$$anonfun$2$$anonfun$1",
    "tweakByValue$$anonfun$1", "tweakByValue$$anonfun$1$$anonfun$1", "tweakConst$$anonfun$1", "tweakHandler$$anonfun$1", "tweakPlus$$anonfun$1", "tweakVal$$anonfun$1",
    "usesLift$$anonfun$1", "usesLift$$anonfun$1$$anonfun$1", "waitAllAsync$$anonfun$1"),
  lcn = Array(-72, 97, 58, -67, 95, 97, 97, 99, 53, 61, 52, 48, 58, 66, 62),
  immutables = Array("java/lang/Object", "loomprobe/Gaps", "scala/Function0", "scala/Function1", "scala/collection/BuildFrom", "scala/collection/immutable/Seq")
)
class Gaps(val n: Int, private val x$impl: Int = 7, private val y$impl: Int = 1) extends EntityImpl {
  @node(tweak = true) @nodeSync def x: Int = x$impl
  def x$queued: NodeFuture[Int] = null
  def x$newNode: Node[Int] = null
  @node @nodeSync def y: Int = y$impl
  def y$queued: NodeFuture[Int] = null
  def y$newNode: Node[Int] = null
  @node(tweak = true) @nodeSync def rate: Int = { Trace.hit("rate"); 2 }
  def rate$queued: NodeFuture[Int] = null
  def rate$newNode: Node[Int] = null
  @node(tweak = true) @nodeSync def other: Int = 1
  def other$queued: NodeFuture[Int] = null
  def other$newNode: Node[Int] = null
  @node(tweak = true) @nodeSync def scaled(k: Int): Int = { Trace.hit("scaled"); k * n }
  def scaled$queued(k: Int): NodeFuture[Int] = null
  def scaled$newNode(k: Int): Node[Int] = null
  @node @nodeSync def usesRate: Int = { Trace.hit("usesRate"); rate * 100 }
  def usesRate$queued: NodeFuture[Int] = null
  def usesRate$newNode: Node[Int] = null
  @node @nodeSync def usesScaled: Int = scaled(1) + scaled(2)
  def usesScaled$queued: NodeFuture[Int] = null
  def usesScaled$newNode: Node[Int] = null
  @node @nodeSync def usesVals: Int = x * 10 + y
  def usesVals$queued: NodeFuture[Int] = null
  def usesVals$newNode: Node[Int] = null

  // the plugin rewrites the target of a tweak to its node, and a constant right-hand side to the $withValue variant
  @node @nodeSync def tweakConst: Int = `given`(value2TweakTarget$node(rate$newNode.asInstanceOf[NodeKey[Int]]).`:=$withValue`(10)) { usesRate }
  def tweakConst$queued: NodeFuture[Int] = null
  def tweakConst$newNode: Node[Int] = null
  @node @nodeSync def tweakArg: Int = `given`(value2TweakTarget$node(scaled$newNode(1).asInstanceOf[NodeKey[Int]]).`:=$withValue`(1000)) { usesScaled }
  def tweakArg$queued: NodeFuture[Int] = null
  def tweakArg$newNode: Node[Int] = null
  @node @nodeSync def tweakVal: Int = `given`(value2TweakTarget$node(x$newNode.asInstanceOf[NodeKey[Int]]).`:=$withValue`(70)) { usesVals }
  def tweakVal$queued: NodeFuture[Int] = null
  def tweakVal$newNode: Node[Int] = null
  @node @nodeSync def tweakByName: Int = `given`(Tweak.byName(value2TweakTarget$node(rate$newNode.asInstanceOf[NodeKey[Int]]) := other + 10)) { `given`(value2TweakTarget$node(other$newNode.asInstanceOf[NodeKey[Int]]).`:=$withValue`(5)) { usesRate } }
  def tweakByName$queued: NodeFuture[Int] = null
  def tweakByName$newNode: Node[Int] = null
  @node @nodeSync def tweakByValue: Int = `given`(Tweak.byValue(value2TweakTarget$node(rate$newNode.asInstanceOf[NodeKey[Int]]).`:=$withValue`(other + 10))) { `given`(value2TweakTarget$node(other$newNode.asInstanceOf[NodeKey[Int]]).`:=$withValue`(5)) { usesRate } }
  def tweakByValue$queued: NodeFuture[Int] = null
  def tweakByValue$newNode: Node[Int] = null
  @node @nodeSync def tweakPlus: Int = `given`(value2TweakTarget$node(rate$newNode.asInstanceOf[NodeKey[Int]]).`:+=$withValue`(3)) { usesRate }
  def tweakPlus$queued: NodeFuture[Int] = null
  def tweakPlus$newNode: Node[Int] = null
  @node @nodeSync def tweakPlusByName: Int = `given`(Tweak.byName(value2TweakTarget$node(rate$newNode.asInstanceOf[NodeKey[Int]]) :+= other + 10)) { usesRate }
  def tweakPlusByName$queued: NodeFuture[Int] = null
  def tweakPlusByName$newNode: Node[Int] = null
  @node @nodeSync def siblingByName: Int = `given`(Tweak.byName(value2TweakTarget$node(rate$newNode.asInstanceOf[NodeKey[Int]]) := other + 10), Tweak.byValue(value2TweakTarget$node(other$newNode.asInstanceOf[NodeKey[Int]]).`:=$withValue`(5))) { usesRate }
  def siblingByName$queued: NodeFuture[Int] = null
  def siblingByName$newNode: Node[Int] = null
  @node @nodeSync def siblingByValue: Int = `given`(Tweak.byValue(value2TweakTarget$node(rate$newNode.asInstanceOf[NodeKey[Int]]).`:=$withValue`(other + 10)), Tweak.byValue(value2TweakTarget$node(other$newNode.asInstanceOf[NodeKey[Int]]).`:=$withValue`(5))) { usesRate }
  def siblingByValue$queued: NodeFuture[Int] = null
  def siblingByValue$newNode: Node[Int] = null
  @node @nodeSync def tweakAll: Int = `given`(Gaps.scaled := { (e: Gaps, k: Int) => e.other + k * 50 }) { usesScaled }
  def tweakAll$queued: NodeFuture[Int] = null
  def tweakAll$newNode: Node[Int] = null

  @node(tweak = true) @nodeSync def total: Int = { Trace.hit("total"); rate + other }
  def total$queued: NodeFuture[Int] = null
  def total$newNode: Node[Int] = null
  def total_:=(t: Int): Seq[Tweak] = Tweaks.byValue(
    value2TweakTarget$node(rate$newNode.asInstanceOf[NodeKey[Int]]).`:=$withValue`(t - 1),
    value2TweakTarget$node(other$newNode.asInstanceOf[NodeKey[Int]]).`:=$withValue`(1))
  @node @nodeSync def tweakHandler: Int = `given`(value2TweakTarget$node(total$newNode.asInstanceOf[NodeKey[Int]]).`:=$withValue`(50)) { rate + other }
  def tweakHandler$queued: NodeFuture[Int] = null
  def tweakHandler$newNode: Node[Int] = null

  @async @nodeSync def plain(k: Int): Int = { Trace.hit("plain"); k + rate }
  def plain$queued(k: Int): NodeFuture[Int] = null
  def plain$newNode(k: Int): Node[Int] = null
  @async @nodeSync def plainTwice: Int = plain(1) + plain(1)
  def plainTwice$queued: NodeFuture[Int] = null
  def plainTwice$newNode: Node[Int] = null
  @async @nodeSync def waitsAsync(i: Int): Int = { Gate.arrive(); Gate.promise.await + i }
  def waitsAsync$queued(i: Int): NodeFuture[Int] = null
  def waitsAsync$newNode(i: Int): Node[Int] = null
  @node @nodeSync def waitAllAsync(xs: List[Int]): Int = xs.apar.map(i => waitsAsync(i)).sum
  def waitAllAsync$queued(xs: List[Int]): NodeFuture[Int] = null
  def waitAllAsync$newNode(xs: List[Int]): Node[Int] = null
  @node(exposeArgTypes = true) @nodeSync def exposed(a: Int, s: String): Int = a + s.length
  def exposed$queued(a: Int, s: String): NodeFuture[Int] = null
  def exposed$newNode(a: Int, s: String): Node[Int] = null
  @async(exposeArgTypes = true) @nodeSync def exposedAsync(a: Int, s: String): Int = a * s.length
  def exposedAsync$queued(a: Int, s: String): NodeFuture[Int] = null
  def exposedAsync$newNode(a: Int, s: String): Node[Int] = null

  @node @nodeSync def blocks(i: Int): Int = Gap.threads.block()
  def blocks$queued(i: Int): NodeFuture[Int] = null
  def blocks$newNode(i: Int): Node[Int] = null
  @node @nodeSync def virtualThreads(xs: List[Int]): Int = xs.apar.map(i => blocks(i)).sum
  def virtualThreads$queued(xs: List[Int]): NodeFuture[Int] = null
  def virtualThreads$newNode(xs: List[Int]): Node[Int] = null
  @node @nodeSync def waitsSync(i: Int): Int = { Gap.syncStacks.arrive(); Gap.syncStacks.promise.await }
  def waitsSync$queued(i: Int): NodeFuture[Int] = null
  def waitsSync$newNode(i: Int): Node[Int] = null
  @node @nodeSync def syncStacks(xs: List[Int]): Int = xs.apar.map(i => syncStack(i)).sum
  def syncStacks$queued(xs: List[Int]): NodeFuture[Int] = null
  def syncStacks$newNode(xs: List[Int]): Node[Int] = null
  @node @nodeSync def syncStack(i: Int): Int = Gap.sync(() => waitsSync(i))
  def syncStack$queued(i: Int): NodeFuture[Int] = null
  def syncStack$newNode(i: Int): Node[Int] = null

  @nodeSync @nodeSyncLift def lift(@nodeLift @nodeLiftByName f: => Int): Int = lift$withNode(toNode(() => f))
  def lift$withNode(f: Node[Int]): Int = f.get + 1
  def lift$queued(f: Node[Int]): Node[Int] = { Trace.hit("lift queued"); f.map(_ + 1).enqueue }
  @node @nodeSync def usesLift(xs: List[Int]): Int = xs.apar.map(k => lift { Trace.hit("lift-lambda"); scaled(k) }).sum
  def usesLift$queued(xs: List[Int]): NodeFuture[Int] = null
  def usesLift$newNode(xs: List[Int]): Node[Int] = null

  @node @nodeSync def serialized(k: Int): Int = { val f = (i: Int) => scaled(i) + k; Gap.roundTrip(f)(3) }
  def serialized$queued(k: Int): NodeFuture[Int] = null
  def serialized$newNode(k: Int): Node[Int] = null
  @node @nodeSync def serializedPure(k: Int): Int = { val f = (i: Int) => i + k; Gap.roundTrip(f)(3) }
  def serializedPure$queued(k: Int): NodeFuture[Int] = null
  def serializedPure$newNode(k: Int): Node[Int] = null
  @node @nodeSync def serializedBoxed(k: String): String = { val f = (i: Int) => k * i; Gap.roundTrip(f)(3) }
  def serializedBoxed$queued(k: String): NodeFuture[String] = null
  def serializedBoxed$newNode(k: String): Node[String] = null
  def lambdaKinds: String = { val k = n; val f = (i: Int) => i + k; val s: Sam = i => i + k; Gap.kind(f) + ", " + Gap.kind(s) }
  @node @nodeSync def sam(k: Int): Int = { val s: Sam = i => { Trace.hit("sam-lambda"); scaled(i) + k }; s.run(3) }
  def sam$queued(k: Int): NodeFuture[Int] = null
  def sam$newNode(k: Int): Node[Int] = null

  override def $info: EntityInfo = Gaps.info
  override def argsHash: Int = 31 * (31 * (31 + n) + x$impl) + y$impl
  override def argsEquals(e: Entity): Boolean = e match { case f: Gaps => f.n == n && f.x$impl == x$impl && f.y$impl == y$impl; case _ => false }
}

trait Gaps$exposed$node { def entity: Gaps; def a: Int; def s: String }
trait Gaps$exposedAsync$node { def entity: Gaps; def a: Int; def s: String }

object Gaps extends EntityCompanionBase[Gaps] {
  // flags: 2 tweakable, 128 has a tweak handler, 256 not cached
  val exposed = new PropertyInfo2[Gaps, Int, String, Int]("exposed", 0L)
  val other = new TwkPropertyInfo0[Gaps, Int]("other", 2L)
  val rate = new TwkPropertyInfo0[Gaps, Int]("rate", 2L)
  val sam = new PropertyInfo1[Gaps, Int, Int]("sam", 0L)
  val scaled = new TwkPropertyInfo1[Gaps, Int, Int]("scaled", 2L)
  val serialized = new PropertyInfo1[Gaps, Int, Int]("serialized", 0L)
  val serializedBoxed = new PropertyInfo1[Gaps, String, String]("serializedBoxed", 0L)
  val serializedPure = new PropertyInfo1[Gaps, Int, Int]("serializedPure", 0L)
  val total = new PropertyInfo0[Gaps, Int]("total", 130L)
  val tweakAll = new PropertyInfo0[Gaps, Int]("tweakAll", 0L)
  val tweakArg = new PropertyInfo0[Gaps, Int]("tweakArg", 0L)
  val tweakByName = new PropertyInfo0[Gaps, Int]("tweakByName", 0L)
  val tweakByValue = new PropertyInfo0[Gaps, Int]("tweakByValue", 0L)
  val tweakConst = new PropertyInfo0[Gaps, Int]("tweakConst", 0L)
  val tweakHandler = new PropertyInfo0[Gaps, Int]("tweakHandler", 0L)
  val tweakPlus = new PropertyInfo0[Gaps, Int]("tweakPlus", 0L)
  val tweakVal = new PropertyInfo0[Gaps, Int]("tweakVal", 0L)
  val usesLift = new PropertyInfo1[Gaps, List[Int], Int]("usesLift", 0L)
  val usesRate = new PropertyInfo0[Gaps, Int]("usesRate", 0L)
  val usesScaled = new PropertyInfo0[Gaps, Int]("usesScaled", 0L)
  val usesVals = new PropertyInfo0[Gaps, Int]("usesVals", 0L)
  val waitAllAsync = new PropertyInfo1[Gaps, List[Int], Int]("waitAllAsync", 0L)
  val tweakPlusByName = new PropertyInfo0[Gaps, Int]("tweakPlusByName", 0L)
  val siblingByName = new PropertyInfo0[Gaps, Int]("siblingByName", 0L)
  val siblingByValue = new PropertyInfo0[Gaps, Int]("siblingByValue", 0L)
  val blocks = new PropertyInfo1[Gaps, Int, Int]("blocks", 0L)
  val waitsSync = new PropertyInfo1[Gaps, Int, Int]("waitsSync", 0L)
  val syncStack = new PropertyInfo1[Gaps, Int, Int]("syncStack", 0L)
  val virtualThreads = new PropertyInfo1[Gaps, List[Int], Int]("virtualThreads", 0L)
  val syncStacks = new PropertyInfo1[Gaps, List[Int], Int]("syncStacks", 0L)
  val x = new TwkPropertyInfo0[Gaps, Int]("x", 258L)
  val y = new PropertyInfo0[Gaps, Int]("y", 256L)
  @transient override val info: ClassEntityInfo = new ClassEntityInfo(classOf[Gaps], false,
    List(exposed, other, rate, sam, scaled, serialized, serializedBoxed, serializedPure, total, tweakAll, tweakArg, tweakByName, tweakByValue, tweakConst,
      tweakHandler, tweakPlus, tweakVal, usesLift, usesRate, usesScaled, usesVals, waitAllAsync, x, y,
      tweakPlusByName, siblingByName, siblingByValue, blocks, waitsSync, syncStack, virtualThreads, syncStacks), Nil, Nil, None)
  val exposedAsync = new AsyncNodeTaskInfo(classOf[Gaps], "exposedAsync", 1L)
}
