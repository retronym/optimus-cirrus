import izumi.reflect.Tag
package m { trait Ent; class Foo[A] extends Ent; object H { class In; case object Leaf } ; object Day extends Enumeration { val Mon = Value } }
object I { def p[T](implicit t: Tag[T]): Unit = println(t.tag.repr + "  #" + t.tag.hashCode)
  type Ints = List[Int]
  def main(a: Array[String]): Unit = { p[Option[Int]]; p[Seq[Double]]; p[m.Foo[String]]; p[m.H.In]; p[m.H.Leaf.type]; p[m.Day.Value]; p[Ints]; p[(Int, String)]; p[m.Ent with Serializable]; p[Array[Byte]]; p[Map[String, List[Int]]] } }
