// Fails -Ycheck:typer on 3.9.0: "non-empty constraint at end of typer". It compiles without the check.
object W { val empty = C(None, Vector.empty) }
final case class C(a: Option[Int], b: Vector[Int], c: Vector[Int] = Vector.empty)
