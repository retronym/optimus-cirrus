package backed.errors
import optimus.platform._

@stored @entity class Fee { @backed @node(tweak = true) def fee: Int = 1; @backed @node(tweak = true) def rate: Int = 1 }
@stored @entity class NotBacked extends Fee {
  @node(tweak = true) override def fee: Int = 2 // error
  @backed @node(tweak = true) override def rate: Int = 2
}
