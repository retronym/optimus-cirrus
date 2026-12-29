package acme
sealed trait Shape { def area: Double }
final case class Square(side: Double) extends Shape { def area: Double = side * side }
object Shape { @deprecated("use Square", "1") def unit: Shape = Square(1) }
