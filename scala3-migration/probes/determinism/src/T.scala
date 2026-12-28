package d
trait T[X] { def v: X = null.asInstanceOf[X]; private def hid = 1; lazy val lz = hid; val fn = (y: Int) => y + hid }
trait U extends T[Int] { override def v = super.v + 1; protected def prot = 2 }
class V2 extends B with U { override def v = prot; def ex(s: S) = s match { case Sub1(_) => 1; case Sub2(_) => 2; case Sub3 => 3 } }
