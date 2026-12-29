import scala.reflect.Selectable.reflectiveSelectable
object Str {
  type R = { def f(a: Array[String]): Int }
  def main(a: Array[String]): Unit = println((new Object { def f(a: Array[String]) = a.length }: R).f(a))
}
