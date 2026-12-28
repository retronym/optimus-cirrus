package loomprobe

import loomprobe.Api.*
import optimus.entity.{ClassEntityInfo, EntityInfo, ModuleEntityInfo}
import optimus.graph.{Node, NodeFuture, PropertyInfo0, PropertyInfo1, PropertyInfo2}
import optimus.platform.*
import optimus.platform.annotations.nodeSync
import optimus.platform.storable.{Entity, EntityCompanionBase, EntityImpl}

// What a Scala 3 plugin would emit for ref/Bar.scala, written by hand.
@loom(nodes = Array("loomprobe/Base", "secret"), immutables = Array("loomprobe/Base"))
trait Base extends Entity {
  @node @nodeSync def inTrait(k: Int): Int = { Trace.hit("inTrait"); k + 1 }
  def inTrait$queued(k: Int): NodeFuture[Int] = null
  def inTrait$newNode(k: Int): Node[Int] = null
  @node @nodeSync private def secret(k: Int): Int = { Trace.hit("secret"); k + 2 }
  private def secret$queued(k: Int): NodeFuture[Int] = null
  private def secret$newNode(k: Int): Node[Int] = null
  @node @nodeSync def viaPrivate(k: Int): Int = secret(k)
  def viaPrivate$queued(k: Int): NodeFuture[Int] = null
  def viaPrivate$newNode(k: Int): Node[Int] = null
  override def $info: EntityInfo = Base.info
}
object Base extends EntityCompanionBase[Base] {
  val inTrait = new PropertyInfo1[Base, Int, Int]("inTrait", 0L)
  val secret = new PropertyInfo1[Base, Int, Int]("secret", 0L)
  val viaPrivate = new PropertyInfo1[Base, Int, Int]("viaPrivate", 0L)
  @transient override val info: ClassEntityInfo =
    new ClassEntityInfo(classOf[Base], false, List(inTrait, secret, viaPrivate), Nil, Nil, None)
}

@loom(
  nodes = Array("loomprobe/Api$", "given", "loomprobe/Bar", "inTrait", "met", "loomprobe/Base", "inTrait", "viaPrivate", "optimus/platform/asyncPar", "map"),
  lambdas = Array("pairInLambda$$anonfun$1", "strings$$anonfun$1", "trivial$$anonfun$1"),
  lcn = Array(58, 68, 57),
  immutables = Array("java/lang/Object", "java/lang/String", "loomprobe/Bar", "loomprobe/Base", "scala/Function0", "scala/Function1", "scala/collection/BuildFrom", "scala/collection/Iterable")
)
class Bar(val n: Int) extends EntityImpl with Base {
  @node @nodeSync def strings(xs: List[Int]): List[String] = xs.apar.map { x => Trace.hit("strings-lambda"); "s" + inTrait(x) }
  def strings$queued(xs: List[Int]): NodeFuture[List[String]] = null
  def strings$newNode(xs: List[Int]): Node[List[String]] = null
  @node @nodeSync def trivial(xs: List[Int]): Int = xs.apar.map(_ => 7).sum
  def trivial$queued(xs: List[Int]): NodeFuture[Int] = null
  def trivial$newNode(xs: List[Int]): Node[Int] = null
  @node @nodeSync def met(tag: String, i: Int): Int = if (Gate.meet(tag)) 1 else 0
  def met$queued(tag: String, i: Int): NodeFuture[Int] = null
  def met$newNode(tag: String, i: Int): Node[Int] = null
  @node @nodeSync def pair: Int = met("direct", 1) + met("direct", 2)
  def pair$queued: NodeFuture[Int] = null
  def pair$newNode: Node[Int] = null
  @node @nodeSync def pairInLambda: Int = `given`(Nil: Seq[Tweak]) { Trace.hit("pair-lambda"); met("lambda", 1) + met("lambda", 2) }
  def pairInLambda$queued: NodeFuture[Int] = null
  def pairInLambda$newNode: Node[Int] = null
  override def $info: EntityInfo = Bar.info
  override def argsHash: Int = 31 + n
  override def argsEquals(e: Entity): Boolean = e match { case f: Bar => f.n == n; case _ => false }
}
object Bar extends EntityCompanionBase[Bar] {
  val strings = new PropertyInfo1[Bar, List[Int], List[String]]("strings", 0L)
  val trivial = new PropertyInfo1[Bar, List[Int], Int]("trivial", 0L)
  val met = new PropertyInfo2[Bar, String, Int, Int]("met", 0L)
  val pair = new PropertyInfo0[Bar, Int]("pair", 0L)
  val pairInLambda = new PropertyInfo0[Bar, Int]("pairInLambda", 0L)
  @transient override val info: ClassEntityInfo =
    new ClassEntityInfo(classOf[Bar], false, List(strings, trivial, met, pair, pairInLambda), List(Base.info), Nil, None)
}

@loom(immutables = Array("loomprobe/Mod$"))
object Mod extends EntityImpl {
  val m_info = new PropertyInfo1[Mod.type, Int, Int]("m", 0L)
  override val $info: EntityInfo = new ModuleEntityInfo(getClass, false, List(m_info), Nil)
  @node @nodeSync def m(k: Int): Int = { Trace.hit("module"); k + 3 }
  def m$queued(k: Int): NodeFuture[Int] = null
  def m$newNode(k: Int): Node[Int] = null
}
