package scprobe

import optimus.examples.platform.entities.SimpleCalcs
import optimus.graph.Node
import optimus.platform._
import scprobe.Api._

/** Compiled by each compiler against its own build of SimpleCalcs. */
object Main {
  def show(what: String)(f: => Any): Unit = println(s"$what = ${try f catch { case t: Throwable => t }}")

  def node(sc: SimpleCalcs, name: String): Node[_] =
    sc.getClass.getMethod(name + "$queued").invoke(sc).asInstanceOf[Node[_]]
  def node(sc: SimpleCalcs, name: String, d: Double): Node[_] =
    sc.getClass.getMethod(name + "$queued", classOf[Double]).invoke(sc, Double.box(d)).asInstanceOf[Node[_]]

  def main(args: Array[String]): Unit = {
    EvaluationContext.initializeWithoutRuntime()
    val sc = SimpleCalcs("n", 7, 1)

    show("values")((sc.name, sc.x, sc.y, sc.a, sc.b(1.5)))
    show("defaults")({ val d = SimpleCalcs(); (d.name, d.x, d.y, d.a) })
    show("named arguments")(SimpleCalcs(y = 3).a)

    show("tweak x")(`given`(sc.x := 10) { (sc.x, sc.a, sc.b(2.0)) })
    show("tweak a")(`given`(sc.a := 100) { (sc.x, sc.a, sc.b(2.0)) })
    show("tweak b(2.0)")(`given`(sc.b(2.0) := -1.0) { (sc.b(2.0), sc.b(3.0)) })
    show("tweak two")(`given`(sc.x := 1, sc.a := 5) { (sc.x, sc.a) })
    show("nested tweaks")(`given`(sc.x := 1) { `given`(sc.x := 2) { sc.a } + sc.a })
    show("relative tweak")(`given`(sc.x :+= 3) { sc.a })
    show("after tweaks")(sc.a)
    show("tweak one instance only")({ val o = SimpleCalcs("other", 7, 1); `given`(sc.x := 10) { (sc.a, o.a) } })
    show("tweak an equal instance")({ val o = SimpleCalcs("n", 7, 1); `given`(sc.x := 10) { o.a } })
    show("property tweak")(`given`(SimpleCalcs.x := 3) { (sc.x, sc.a, SimpleCalcs("o", 0, 0).a) })
    show("property tweak with key")(`given`(SimpleCalcs.b := ((e: SimpleCalcs, f: Double) => f + 1)) { sc.b(4.0) })

    show("equal arguments")(SimpleCalcs("n", 7, 1) == sc)
    show("equal hash codes")(SimpleCalcs("n", 7, 1).hashCode == sc.hashCode)
    show("hash code")(sc.hashCode)
    show("other name, x, y")((SimpleCalcs("m", 7, 1) == sc, SimpleCalcs("n", 8, 1) == sc, SimpleCalcs("n", 7, 2) == sc))
    show("equality ignores tweaks")(`given`(sc.x := 10) { (SimpleCalcs("n", 7, 1) == sc, SimpleCalcs("n", 10, 1) == sc) })
    show("unique instance")({ val u = SimpleCalcs.uniqueInstance("n", 7, 1); (u == u, u == sc, u.a) })

    show("nodes are cached")((node(sc, "a") eq node(sc, "a"), node(sc, "b", 2.0) eq node(sc, "b", 2.0)))
    show("cached across equal instances")(node(sc, "a") eq node(SimpleCalcs("n", 7, 1), "a"))
    show("node classes")(List(node(sc, "x"), node(sc, "y"), node(sc, "a"), node(sc, "b", 2.0)).map { n =>
      (n.getClass.getSuperclass.getSimpleName, n.getClass.getName.replaceAll("/.*", ""), n.executionInfo)
    })
    show("$info")((sc.$info eq SimpleCalcs.info, sc.$info, sc.$info.isStorable, sc.getClass.getSuperclass.getSimpleName))
    show("properties")(SimpleCalcs.info.properties.map { p =>
      (p.name, p.getClass.getSimpleName, p.isTweakable, p.isDirectlyTweakable, p.getCacheable)
    })
    System.exit(0)
  }
}
