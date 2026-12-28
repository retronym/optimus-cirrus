package nested.errors
import optimus.platform._

@stored @entity class Kid(val n: Int)
@stored @entity class Parent(
    @stored(childToParent = true) val a: Kid, // error
    @stored(childToParent = true) val b: Seq[Kid], // error
    @stored(childToParent = true) val c: Set[Int], // error
    @stored(childToParent = true) val ok: Set[Kid])
