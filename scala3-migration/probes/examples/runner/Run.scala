package optimus.examplesrun

import optimus.graph._
import optimus.platform._
import optimus.platform.dsi.bitemporal.DSI
import optimus.platform.runtime._

/** Runs one or more apps, separated by --, against a DAL in memory. An app uses the environment of the thread if there is one, and would
 *  otherwise look for a DAL broker. */
object Run {
  def main(args: Array[String]): Unit = {
    val dal = new MemoryDsi
    val components = new RuntimeComponents(new MockRuntimeConfiguration("test")) { override def createDsi(): DSI = dal }
    // The public export can't compile the method that sends an app's arguments to the telemetry service.
    val published = optimus.platform.util.ArgumentPublisher.getClass.getDeclaredFields.find(_.getName.endsWith("published")).get
    published.setAccessible(true)
    published.set(optimus.platform.util.ArgumentPublisher, true)
    def run(rest: List[String]): Unit = if (rest.nonEmpty) {
      val (app, others) = rest.span(_ != "--")
      EvaluationContext.initializeWithNewInitialTime(components.createUntweakedScenarioState())
      println(s"== ${app.head}")
      Class.forName(app.head).getMethod("main", classOf[Array[String]]).invoke(null, app.tail.toArray)
      run(others.drop(1))
    }
    run(args.toList)
    System.exit(0)
  }
}
