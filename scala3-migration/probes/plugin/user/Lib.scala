package opt
import scala.annotation.StaticAnnotation
class entityA extends StaticAnnotation
class nodeLiftA extends StaticAnnotation
trait Entity { def entityInfo: String = getClass.getSimpleName }
trait EntityCompanion[E] { def info: String = "companion:" + getClass.getSimpleName }
class Node[+T](val v: T) { override def toString = s"Node($v)" }
object Api {
  def asNode[T](t: T): Node[T] = sys.error("plugin did not run")
  def lift[T](@nodeLiftA f: => T): T = f
  def liftF[A, T](a: A)(@nodeLiftA f: A => T): T = f(a)
}
class PropertyInfo0[E, R](val name: String, val f: E => R)
object PropertyInfo0 { def mk[E, R](n: String, f: E => R): PropertyInfo0[E, R] = new PropertyInfo0(n, f) }
class PropertyInfo1[E, A, R](val name: String, val f: E => A => R)
object PropertyInfo1 { def mk[E, A, R](n: String, f: E => A => R): PropertyInfo1[E, A, R] = new PropertyInfo1(n, f) }
class PropertyInfo2[E, A, B, R](val name: String, val f: E => (A, B) => R)
object PropertyInfo2 { def mk[E, A, B, R](n: String, f: E => (A, B) => R): PropertyInfo2[E, A, B, R] = new PropertyInfo2(n, f) }
