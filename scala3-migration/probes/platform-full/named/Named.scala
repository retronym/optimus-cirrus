package optimus.named
import optimus.platform._
import optimus.platform.pickling._

object Day extends Enumeration { type Day = Value; val Mon, Tue = Value }

/** Values whose types the code names. Pickling them must not start reflection, so run.sh looks at the classes that this loads. */
object Main {
  def trip[T: TypeDescOf](t: T): Unit = {
    val out = new PropertyMapOutputStream
    out.write(t, Registry.picklerOf[T])
    println("### " + Registry.unpicklerOf[T].unpickle(out.value, new PickledMapWrapper(PickledProperties(Map.empty[String, Any]))))
  }
  def main(args: Array[String]): Unit = {
    EvaluationContext.initializeWithoutRuntime()
    trip(Map("a" -> Option(1), "b" -> None)); trip(Set(Day.Tue)); trip((1, "x", Vector(2.5))); trip(java.time.LocalDate.of(2026, 1, 2)); trip(Seq(java.util.concurrent.TimeUnit.DAYS))
    System.exit(0)
  }
}
