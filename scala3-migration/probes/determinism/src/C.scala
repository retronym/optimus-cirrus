package d
class C { def h = new B().m; def loc = { case class K(i: Int); K(1).i }; def k = { case class K(j: String); K("").j }
  def by(x: => Int) = x; def t = by { try { h } finally println("x") }; def spec(f: Int => Long) = f(1); def sp = spec(_.toLong) }
