package loomprobe

import optimus.platform.EvaluationContext

/** One caller for both builds of Foo. waitAll hangs unless its lambda bodies run as concurrent nodes. */
object Main {
  def show(what: String)(f: => Any): Unit = println(s"$what = ${try f catch { case t: Throwable => t }}")
  def main(args: Array[String]): Unit = {
    EvaluationContext.initializeWithoutRuntime()
    val foo = new Foo(5)
    show("base")(foo.base)
    show("plus(1), twice")((foo.plus(1), foo.plus(1)))
    show("sum(1, 2, 3)")(foo.sum(List(1, 2, 3)))
    show("lifted(1)")(foo.lifted(1))
    show("viaHidden(1)")(foo.viaHidden(1))
    show("waitAll(1, 2, 3)")(foo.waitAll(List(1, 2, 3)))
    show("plus$queued")(foo.getClass.getMethod("plus$queued", classOf[Int]).invoke(foo, Int.box(1)).getClass.getName)
    val bar = new Bar(5)
    show("trait node")(bar.inTrait(1))
    show("private trait node")(bar.viaPrivate(1))
    show("module node")(Mod.m(1))
    show("adapted lambda")(bar.strings(List(1, 2)))
    show("trivial lambda")(bar.trivial(List(1, 2)))
    show("reordered calls")(bar.pair)
    show("reordered calls in lambda")(bar.pairInLambda)
    Trace.report()
    System.exit(0)
  }
}
