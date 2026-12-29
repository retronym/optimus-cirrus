package backed.errors
import optimus.platform._

@entity class Temp { @backed @node(tweak = true) def a: Int = 1 } // error
@stored @entity class Rules {
  @backed def plain: Int = 1 // error
  @backed @node def untweakable: Int = 1 // error
  @backed @node(tweak = true) def params(i: Int): Int = i // error
  @backed @node(tweak = true) def handled: Int = 1 // error
  def handled_:=(i: Int): Seq[Tweak] = Nil
  @backed val value: Int = 1 // error
  @backed @node(tweak = true) def ok: Int = 1
}
class Plain { @backed @node(tweak = true) def a: Int = 1 } // error
