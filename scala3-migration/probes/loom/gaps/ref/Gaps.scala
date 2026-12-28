package loomprobe

import loomprobe.Api._
import optimus.graph.{Node, NodeFuture}
import optimus.platform._
import optimus.platform.annotations._
import optimus.platform.PluginHelpers.toNode

@entity class Gaps(val n: Int, @node(tweak = true) val x: Int = 7, @node val y: Int = 1) {
  @node(tweak = true) def rate: Int = { Trace.hit("rate"); 2 }
  @node(tweak = true) def other: Int = 1
  @node(tweak = true) def scaled(k: Int): Int = { Trace.hit("scaled"); k * n }
  @node def usesRate: Int = { Trace.hit("usesRate"); rate * 100 }
  @node def usesScaled: Int = scaled(1) + scaled(2)
  @node def usesVals: Int = x * 10 + y

  @node def tweakConst: Int = `given`(rate := 10) { usesRate }
  @node def tweakArg: Int = `given`(scaled(1) := 1000) { usesScaled }
  @node def tweakVal: Int = `given`(x := 70) { usesVals }
  @node def tweakByName: Int = `given`(Tweak.byName(rate := other + 10)) { `given`(other := 5) { usesRate } }
  @node def tweakByValue: Int = `given`(Tweak.byValue(rate := other + 10)) { `given`(other := 5) { usesRate } }
  @node def tweakPlus: Int = `given`(rate :+= 3) { usesRate }
  @node def tweakPlusByName: Int = `given`(Tweak.byName(rate :+= other + 10)) { usesRate }
  @node def siblingByName: Int = `given`(Tweak.byName(rate := other + 10), Tweak.byValue(other := 5)) { usesRate }
  @node def siblingByValue: Int = `given`(Tweak.byValue(rate := other + 10), Tweak.byValue(other := 5)) { usesRate }
  @node def tweakAll: Int = `given`(Gaps.scaled := { (e: Gaps, k: Int) => e.other + k * 50 }) { usesScaled }

  @node(tweak = true) def total: Int = { Trace.hit("total"); rate + other }
  def total_:=(t: Int): Seq[Tweak] = Tweaks.byValue(rate := t - 1, other := 1)
  @node def tweakHandler: Int = `given`(total := 50) { rate + other }

  @async def plain(k: Int): Int = { Trace.hit("plain"); k + rate }
  @async def plainTwice: Int = plain(1) + plain(1)
  @async def waitsAsync(i: Int): Int = { Gate.arrive(); Gate.promise.await + i }
  @node def waitAllAsync(xs: List[Int]): Int = xs.apar.map(i => waitsAsync(i)).sum
  @node(exposeArgTypes = true) def exposed(a: Int, s: String): Int = a + s.length
  @async(exposeArgTypes = true) def exposedAsync(a: Int, s: String): Int = a * s.length

  @node def blocks(i: Int): Int = Gap.threads.block()
  @node def virtualThreads(xs: List[Int]): Int = xs.apar.map(i => blocks(i)).sum
  @node def waitsSync(i: Int): Int = { Gap.syncStacks.arrive(); Gap.syncStacks.promise.await }
  @node def syncStacks(xs: List[Int]): Int = xs.apar.map(i => syncStack(i)).sum
  @node def syncStack(i: Int): Int = Gap.sync(() => waitsSync(i))

  @nodeSync @nodeSyncLift def lift(@nodeLift @nodeLiftByName f: => Int): Int = lift$withNode(toNode(f _))
  def lift$withNode(f: Node[Int]): Int = f.get + 1
  def lift$queued(f: Node[Int]): Node[Int] = { Trace.hit("lift queued"); f.map(_ + 1).enqueue }
  @node def usesLift(xs: List[Int]): Int = xs.apar.map(k => lift { Trace.hit("lift-lambda"); scaled(k) }).sum

  @node def serialized(k: Int): Int = { val f = (i: Int) => scaled(i) + k; Gap.roundTrip(f)(3) }
  @node def serializedPure(k: Int): Int = { val f = (i: Int) => i + k; Gap.roundTrip(f)(3) }
  @node def serializedBoxed(k: String): String = { val f = (i: Int) => k * i; Gap.roundTrip(f)(3) }
  def lambdaKinds: String = { val k = n; val f = (i: Int) => i + k; val s: Sam = i => i + k; Gap.kind(f) + ", " + Gap.kind(s) }
  @node def sam(k: Int): Int = { val s: Sam = i => { Trace.hit("sam-lambda"); scaled(i) + k }; s.run(3) }
}
