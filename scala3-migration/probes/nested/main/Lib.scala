package enest
import optimus.platform._
import enest.Api._

/** Shapes of enclosing code that Main leaves out. user/ uses them from another compilation. */
class Lib(val tag: String) {
  @entity final class Fin(val id: Int) { @node def twice: Int = id * 2 }
  @entity private class Quiet(val id: Int) { @node def twice: Int = id * 2 }
  @entity private[enest] class Friend(val id: Int) { @node(tweak = true) def twice: Int = id * 2 }
  def quiet(i: Int): Any = Quiet(i)
  @entity class Gen[A <: AnyRef](val a: A) { @node(tweak = true) def get: A = a; @node(tweak = true) def size: Int = 1; @node def pair[B](b: B): (A, B) = (a, b) }
  @entity class Dep(val a: Any) { @node def same(x: Any)(y: x.type): Boolean = x == y; @node def ordered[T: Ordering](a: T, b: T): T = implicitly[Ordering[T]].max(a, b) }
  @entity class Base(val n: Int) { @node(tweak = true) def v: Int = n; @node def text: String = tag + v }
  @entity class Two(val x: Int, val y: Int = 7) { def this(s: String) = this(s.length); @node def sum: Int = x + y; @node(tweak = true) val nv: Int = x * 2; @async def later(i: Int): Int = sum + i }
}
object Lib { val early = new Lib("early").Base(1).text; @entity class Static(val n: Int) { @node def v: Int = n } }
private[enest] case class Holding(s: String) { @entity class InCase(val n: Int) { @node(tweak = true) def v: String = s + n } }
trait Service { type Out; def out: Out; @entity class Run(val i: Int) { @node def result: Out = out } }
