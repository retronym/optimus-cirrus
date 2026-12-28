package scprobe

import optimus.platform.*
import scprobe.Api.*

@entity class Caller(val p: Priv) {
  @node def reordered: Int = p.pair("node")
}

object InlineMain {
  def check(what: String)(actual: => Any, expected: Any): Unit =
    println(s"$what = ${try { val a = actual; if (a == expected) "ok" else s"$a, expected $expected" } catch { case t: Throwable => t }}")

  def main(args: Array[String]): Unit = {
    EvaluationContext.initializeWithoutRuntime()
    val p = new Priv(1)
    check("private node")(p.direct(2), 201)
    check("cached as a node")({ p.direct(2); Runs.count.get }, 1)
    check("tweak seen through it")(`given`(p.x := 5) { p.direct(2) }, 205)
    check("on another instance")(p.onAnother(new Priv(3), 4), 403)
    check("called from the companion")(Priv.fromCompanion(p, 6), 601)
    // 2 if the calls were concurrent. See LoomAnnotation for why they are not.
    check("calls run one after another")(new Caller(p).reordered, 1)
    System.exit(0)
  }
}
