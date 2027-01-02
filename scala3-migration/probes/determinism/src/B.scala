package d
class B extends T[Int] { def g(a: A) = a.q(); def m = v + 1; val anon = new T[String] { override def v = "x" }
  def pat(x: Any) = x match { case A.K(1, s) => s; case s: Sub1 => s.n; case _ => "no" } }
sealed trait S; case class Sub1(n: String) extends S; case class Sub2(k: Long) extends S; case object Sub3 extends S
