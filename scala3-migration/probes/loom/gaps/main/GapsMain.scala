package loomprobe

import optimus.platform.EvaluationContext

/** One caller for both builds of Gaps. Each case gets a fresh entity, so nothing is served from another case's cache. */
object GapsMain {
  def show(what: String)(f: => Any): Unit = println(s"$what = ${try f catch { case t: Throwable => t }}")
  private var next = 3
  def fresh(): Gaps = { next += 1; new Gaps(n = 3, x = 7, y = next) }

  /** What user plugins see of a node with exposeArgTypes: its trait, and its arguments by name. */
  def exposed(e: Gaps, name: String): String = {
    val node = e.getClass.getMethod(name + "$newNode", classOf[Int], classOf[String]).invoke(e, Int.box(4), "abc")
    val itf = Class.forName(s"loomprobe.Gaps$$$name$$node")
    itf.isInstance(node) + " " + List("a", "s").map(a => itf.getMethod(a).invoke(node)) + " entity=" + (itf.getMethod("entity").invoke(node) eq e)
  }
  def fields(e: Gaps): List[String] = e.getClass.getMethod("scaled$newNode", classOf[Int]).invoke(e, Int.box(1)).getClass.getDeclaredFields.map(_.getName).toList

  def main(args: Array[String]): Unit = {
    EvaluationContext.initializeWithoutRuntime()
    show("no tweak: rate, scaled, vals")((fresh().usesRate, fresh().usesScaled, fresh().usesVals - next))
    show("tweak to a constant")(fresh().tweakConst)
    show("tweak one argument of a node")(fresh().tweakArg)
    show("tweak a constructor val")(fresh().tweakVal - next)
    show("tweak by name")(fresh().tweakByName)
    show("tweak by value")(fresh().tweakByValue)
    show("tweak with :+=")(fresh().tweakPlus)
    show("tweak with :+= by name")(fresh().tweakPlusByName)
    show("tweak by name, beside a tweak it reads")(fresh().siblingByName)
    show("tweak by value, beside a tweak it reads")(fresh().siblingByValue)
    show("tweak all arguments of a node")(fresh().tweakAll)
    show("tweak through a handler")(fresh().tweakHandler)
    show("@async, twice")(fresh().plainTwice)
    show("@async, concurrent")(fresh().waitAllAsync(List(1, 2, 3)))
    show("val node")(fresh().getClass.getMethod("x$newNode").invoke(fresh()).getClass.getSimpleName)
    show("exposed @node")((fresh().exposed(4, "abc"), exposed(fresh(), "exposed")))
    show("exposed @async")((fresh().exposedAsync(4, "abc"), exposed(fresh(), "exposedAsync")))
    show("argument names")(fields(fresh()))
    // the calling thread is a platform thread, and may run one of the three
    show("3 blocked bodies, at least 2 on virtual threads")(fresh().virtualThreads(List(1, 2, 3)) >= 2)
    show("sync stacks blocked at once")(fresh().syncStacks((1 to Gap.stacks).toList))
    show("@nodeSyncLift")(fresh().usesLift(List(1, 2)))
    // the agent adds this overload, for call sites that pass the argument by name
    show("@nodeSyncLift, queued")(classOf[Gaps].getMethod("lift$queued", classOf[Function0[_]]).invoke(fresh(), () => 4).asInstanceOf[optimus.graph.NodeFuture[Int]].get$)
    show("serialized lambda, captures this")(fresh().serialized(1))
    show("serialized lambda, captures a value")(fresh().serializedPure(1))
    show("serialized lambda, boxed argument")(fresh().serializedBoxed("ab"))
    show("lambda kinds: function, other SAM")(fresh().lambdaKinds)
    show("node called from other SAM")(fresh().sam(1))
    Trace.reportCounts()
    System.exit(0)
  }
}
