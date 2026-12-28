package kr
import optimus.platform._
@embeddable final case class Leg(n: Int, who: String)
@stored @entity class Desk(@key val name: String, val size: Int)
@stored @entity class Deal(@key val id: Int, val desk: Desk, val more: Seq[Desk], val maybe: Option[Desk], val leg: Leg, val pair: (Desk, Int), @node val nd: Desk, @node val nq: Int) {
  val total: Int = id + 1
  @node(tweak = true) val tw: Int = 3
  @node def sizes: Int = desk.size + nd.size + nq + tw
}
@event class Ev(@key val id: String, val desk: Desk, val at: Int)
@stored @entity trait Owned { val owner: Desk; val dflt: Int = 7; val spare: Option[Desk] = None }
@stored @entity class Boat(val owner: Desk, val len: Int) extends Owned { private val hidden: Int = len + 1; def h = hidden }
@entity class Plain(val d: Desk, val q: Int, @node val nd: Desk)
