// The tree checker of Scala 3.9.0 rejects this file after lambda lifting (-Ycheck:all), but the program runs. core has the same shape in ExperimentalAsyncIterator2.
trait It { def go(): AnyRef }
object O {
  def run(n: Int): It = {
    val id = n + 1
    new It {
      private class Inner { def r = id }
      def go() = { val f = new It { def go() = new Inner }; f.go() }
    }
  }
  def main(a: Array[String]): Unit = println(run(1).go().getClass.getName)
}
