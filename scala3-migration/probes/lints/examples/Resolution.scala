package ex
// scalac doesn't report this: a different instance wins under Scala 3's rules, on both compilers.
trait Show[-T] { def name: String }
object Show {
  implicit val any: Show[Any] = new Show[Any] { def name = "any" }
  implicit val string: Show[String] = new Show[String] { def name = "string" }
}
object Resolution {
  def main(args: Array[String]): Unit = {
    println(implicitly[Show[String]].name) // differs
    println(implicitly[Show[Int]].name)
  }
}
