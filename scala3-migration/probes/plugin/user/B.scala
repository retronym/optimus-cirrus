package b
import a._
import opt._
object Main {
  def main(args: Array[String]): Unit = {
    val f = new Foo(41)
    val e: Entity = f
    println(e.entityInfo + " " + Foo.info + " " + Foo.bar)
    val p: PropertyInfo0[Foo, List[Int]] = Foo.baz
    println("typed info: " + p.f(f))
    println(Api.asNode(f.bar(1)))
  }
}
