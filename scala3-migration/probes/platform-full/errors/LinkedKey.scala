package nested.errors
import optimus.platform._

@stored @entity class Kid2(val n: Int)
@stored @entity class Parent2(@key @stored(childToParent = true) val a: Set[Kid2]) // error
