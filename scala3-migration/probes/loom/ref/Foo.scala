package loomprobe

import loomprobe.Api._
import optimus.platform._

@entity class Foo(val n: Int) {
  @node def base: Int = { Trace.hit("base"); n * 2 }
  @node def plus(k: Int): Int = { Trace.hit("plus"); base + k }
  @node def sum(xs: List[Int]): Int = { Trace.hit("sum"); xs.apar.map { x => Trace.hit("sum-lambda"); plus(x) }.sum }
  @node def lifted(k: Int): Int = { Trace.hit("lifted"); `given`(Nil: Seq[Tweak]) { Trace.hit("lifted-lambda"); plus(k) + n } }
  @node private def hidden(k: Int): Int = { Trace.hit("hidden"); plus(k) * 10 }
  @node def viaHidden(k: Int): Int = { val f = () => hidden(k); f() }
  @node def waits(i: Int): Int = { Gate.arrive(); Trace.hit("waits"); Gate.promise.await + i }
  @node def waitAll(xs: List[Int]): Int = xs.apar.map(x => waits(x)).sum
}
