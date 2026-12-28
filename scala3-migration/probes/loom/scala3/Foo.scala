package loomprobe

import loomprobe.Api.*
import optimus.entity.{ClassEntityInfo, EntityInfo}
import optimus.graph.{Node, NodeFuture, PropertyInfo0, PropertyInfo1}
import optimus.platform.*
import optimus.platform.annotations.nodeSync
import optimus.platform.storable.{Entity, EntityCompanionBase, EntityImpl}

// What a Scala 3 plugin would emit for ref/Foo.scala, written by hand.
@loom(
  nodes = Array("loomprobe/Api$", "given", "loomprobe/Foo", "base", "hidden", "plus", "waits", "optimus/graph/NodePromise", "await", "optimus/platform/asyncPar", "map"),
  lambdas = Array("sum$$anonfun$1", "lifted$$anonfun$1", "waitAll$$anonfun$1"),
  lcn = Array(75, 83, 57),
  immutables = Array("java/lang/Object", "loomprobe/Foo", "scala/Function0", "scala/Function1", "scala/collection/BuildFrom", "scala/collection/Iterable")
)
class Foo(val n: Int) extends EntityImpl {
  @node @nodeSync def base: Int = { Trace.hit("base"); n * 2 }
  def base$queued: NodeFuture[Int] = null
  def base$newNode: Node[Int] = null
  @node @nodeSync def plus(k: Int): Int = { Trace.hit("plus"); base + k }
  def plus$queued(k: Int): NodeFuture[Int] = null
  def plus$newNode(k: Int): Node[Int] = null
  @node @nodeSync def sum(xs: List[Int]): Int = { Trace.hit("sum"); xs.apar.map { x => Trace.hit("sum-lambda"); plus(x) }.sum }
  def sum$queued(xs: List[Int]): NodeFuture[Int] = null
  def sum$newNode(xs: List[Int]): Node[Int] = null
  @node @nodeSync def lifted(k: Int): Int = { Trace.hit("lifted"); `given`(Nil: Seq[Tweak]) { Trace.hit("lifted-lambda"); plus(k) + n } }
  def lifted$queued(k: Int): NodeFuture[Int] = null
  def lifted$newNode(k: Int): Node[Int] = null
  @node @nodeSync private def hidden(k: Int): Int = { Trace.hit("hidden"); plus(k) * 10 }
  private def hidden$queued(k: Int): NodeFuture[Int] = null
  private def hidden$newNode(k: Int): Node[Int] = null
  @node @nodeSync def viaHidden(k: Int): Int = { val f = () => hidden(k); f() }
  def viaHidden$queued(k: Int): NodeFuture[Int] = null
  def viaHidden$newNode(k: Int): Node[Int] = null
  @node @nodeSync def waits(i: Int): Int = { Gate.arrive(); Trace.hit("waits"); Gate.promise.await + i }
  def waits$queued(i: Int): NodeFuture[Int] = null
  def waits$newNode(i: Int): Node[Int] = null
  @node @nodeSync def waitAll(xs: List[Int]): Int = xs.apar.map(x => waits(x)).sum
  def waitAll$queued(xs: List[Int]): NodeFuture[Int] = null
  def waitAll$newNode(xs: List[Int]): Node[Int] = null

  override def $info: EntityInfo = Foo.info
  override def argsHash: Int = 31 + n
  override def argsEquals(e: Entity): Boolean = e match { case f: Foo => f.n == n; case _ => false }
}

object Foo extends EntityCompanionBase[Foo] {
  val base = new PropertyInfo0[Foo, Int]("base", 0L)
  val plus = new PropertyInfo1[Foo, Int, Int]("plus", 0L)
  val sum = new PropertyInfo1[Foo, List[Int], Int]("sum", 0L)
  val lifted = new PropertyInfo1[Foo, Int, Int]("lifted", 0L)
  val hidden = new PropertyInfo1[Foo, Int, Int]("hidden", 0L)
  val viaHidden = new PropertyInfo1[Foo, Int, Int]("viaHidden", 0L)
  val waits = new PropertyInfo1[Foo, Int, Int]("waits", 0L)
  val waitAll = new PropertyInfo1[Foo, List[Int], Int]("waitAll", 0L)
  @transient override val info: ClassEntityInfo =
    new ClassEntityInfo(classOf[Foo], false, List(base, plus, sum, lifted, hidden, viaHidden, waits, waitAll), Nil, Nil, None)
}
