/** Calls that compile on both compilers and give another result, as each compiler resolves another member. compare.py reports each of these lines. */
object Results {
  def at(when: String, seconds: Double) = seconds
  def at(when: java.util.Date, seconds: Double) = seconds
  def id(name: String, n: Long) = n
  def id(name: java.util.Date, n: Long) = n
  class Counter { val n = Int.MinValue }
  def run[A](name: String)(a: A): A = { print(name + " "); a }

  def main(args: Array[String]): Unit = {
    val i = Int.MaxValue
    println("overloads that take a Double here, 7 / 2: " + at("", 7 / 2))
    println("overloads that take a Long here, i * 2: " + id("", i * 2))
    val c = new Counter
    val boxed: java.lang.Long = c.n - 1
    println("java.lang.Long, Int.MinValue - 1: " + boxed)
    println("factory of a case class with a private constructor: " + All(List(1)))
    for { x <- List(1, 2); y = run("bind" + x)(x) } run("body" + y)(y)
    println()
  }
}
case class All private (xs: List[Int])
object All { def apply(xs: Seq[Int]): Any = if (xs.size == 1) xs.head else new All(xs.toList) }
