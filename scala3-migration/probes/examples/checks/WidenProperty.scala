package optimus.examplesrun

import optimus.platform._

@stored @entity class Rate(@key val name: String, val value: Double)
@event class SetRate

/** `value = 5` compiles because an Int widens to a Double. What the DAL gets shows whether anything converts it. */
object WidenProperty extends OptimusApp {
  @entersGraph override def run(): Unit = {
    newEvent(SetRate.uniqueInstance()) { DAL.put(Rate("a", 1.5)) }
    given(validTimeAndTransactionTimeNow) { newEvent(SetRate.uniqueInstance()) { DAL.modify(Rate.get("a"))(value = 5) } }
    given(validTimeAndTransactionTimeNow) {
      println("stored as " + DAL.debug.getByRef(Rate.get("a").dal$entityRef).serialized.properties("value").getClass)
      println("reads back as " + scala.util.Try(Rate.get("a").value))
    }
  }
}
