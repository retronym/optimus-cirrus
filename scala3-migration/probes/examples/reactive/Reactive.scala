package optimus.platform.reactive

import java.util.concurrent.LinkedBlockingQueue
import optimus.graph._
import optimus.platform._
import optimus.platform.annotations.nodeLift
import scala.util.Try

/** What the talk uses of the reactive module, which the public export leaves out: a source sets a tweakable node, and a target gets the value of
 *  a node again after each change. */
class OutputTick
abstract class DataSource[T] {
  private[reactive] var publishTo: T => Unit = _ => ()
  protected def publishData(t: T): Unit = publishTo(t)
  def doStart(): Unit
}
abstract class Target[T] {
  private[reactive] def send(t: Try[T]): Unit = output(t, new OutputTick)
  protected def output(t: Try[T], meta: OutputTick): Unit
}

class ReactiveApplication {
  private var sources = List.empty[(DataSource[Any], NodeKey[Any])]
  private var targets = List.empty[(Target[Any], NodeKey[Any])]
  private[reactive] def source(s: DataSource[_], k: NodeKey[_]): Unit = sources ::= ((s.asInstanceOf[DataSource[Any]], k.asInstanceOf[NodeKey[Any]]))
  private[reactive] def target(t: Target[_], k: NodeKey[_]): Unit = targets ::= ((t.asInstanceOf[Target[Any]], k.asInstanceOf[NodeKey[Any]]))

  /** Evaluates on the caller's thread, and ends the program after as many outputs as the property reactive.outputs says. */
  @entersGraph def createEvaluator: Unit = {
    val ticks = new LinkedBlockingQueue[(NodeKey[Any], Any)]
    for ((s, k) <- sources) { s.publishTo = v => ticks.put((k, v)); s.doStart() }
    var values = Map.empty[NodeKey[Any], Any]
    var outputs = 0
    while (true) {
      val tweaks = values.toList.map { case (k, v) => Tweak.byValue(new InstancePropertyTarget[Any, Any => Any](k) := v) }
      given(tweaks) { for ((t, k) <- targets) t.send(Try(ReactiveApplication.value(k))) }
      outputs += 1
      if (outputs == Integer.getInteger("reactive.outputs", 0)) System.exit(0)
      values += ticks.take()
    }
  }
}
object ReactiveApplication {
  @node def value(k: NodeKey[Any]): Any = k match { case n: Node[_] => n.lookupAndGet }
}

object dsl {
  private val current = new ThreadLocal[ReactiveApplication]
  def react()(bindings: => Any): ReactiveApplication = {
    val app = new ReactiveApplication
    current.set(app)
    try bindings finally current.remove()
    app
  }
  implicit class SourceOps[T](private val s: DataSource[T]) {
    @nodeLift def -->(v: T): Unit = optimus.core.needsPlugin
    def `-->$node`(k: NodeKey[T]): Unit = current.get.source(s, k)
  }
  implicit class TargetOps[T](private val t: Target[T]) {
    @nodeLift def <--(v: T): Unit = optimus.core.needsPlugin
    def `<--$node`(k: NodeKey[T]): Unit = current.get.target(t, k)
  }
}
