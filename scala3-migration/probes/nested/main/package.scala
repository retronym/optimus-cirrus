import optimus.platform._
package object epkg { class InPkg(val k: Int) { @entity class E(val n: Int) { @node(tweak = true) def v: Int = n + k } } }
