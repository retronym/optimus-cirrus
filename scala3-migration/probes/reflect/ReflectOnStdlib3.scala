class Foo(val a: Int)
object R { def main(a: Array[String]): Unit = { println(scala.util.Properties.versionNumberString); val u = scala.reflect.runtime.universe; println(u.typeOf[Foo].members.size) } }
