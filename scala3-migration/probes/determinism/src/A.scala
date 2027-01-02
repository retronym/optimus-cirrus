package d
class A { def f(b: B) = b.g(this); val l = List(1).map(x => x + 1).map(_.toString); lazy val z = new C().h
  private def p = 1; def q = () => p; object In { val v = p } 
  def loc = { def go(x: Int): Int = if (x == 0) p else go(x - 1); class Loc { def y = go(2) }; new Loc().y } }
object A { private val secret = 3; def s = (x: Int) => x + secret; case class K(a: Int, b: String) }
