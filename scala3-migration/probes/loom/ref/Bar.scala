package loomprobe

import loomprobe.Api._
import optimus.platform._

@entity trait Base {
  @node def inTrait(k: Int): Int = { Trace.hit("inTrait"); k + 1 }
  @node private def secret(k: Int): Int = { Trace.hit("secret"); k + 2 }
  @node def viaPrivate(k: Int): Int = secret(k)
}
@entity class Bar(val n: Int) extends Base {
  @node def strings(xs: List[Int]): List[String] = xs.apar.map { x => Trace.hit("strings-lambda"); "s" + inTrait(x) }
  @node def trivial(xs: List[Int]): Int = xs.apar.map(_ => 7).sum
  @node def met(tag: String, i: Int): Int = if (Gate.meet(tag)) 1 else 0
  @node def pair: Int = met("direct", 1) + met("direct", 2)
  @node def pairInLambda: Int = `given`(Nil: Seq[Tweak]) { Trace.hit("pair-lambda"); met("lambda", 1) + met("lambda", 2) }
}
@entity object Mod {
  @node def m(k: Int): Int = { Trace.hit("module"); k + 3 }
}
