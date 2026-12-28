package opt
import scala.annotation.StaticAnnotation
class entityA extends StaticAnnotation
class nodeA extends StaticAnnotation
trait Entity { def entityInfo: String = getClass.getSimpleName }
trait EntityCompanion[E] { def info: String = "companion:" + getClass.getSimpleName }
case class PropertyInfo(name: String)
class Node[T](val v: T) { override def toString = s"Node($v)" }
object Api { def asNode[T](t: T): Node[T] = sys.error("plugin did not run") }
class PropertyInfo0[E, R](val f: E => R)
object PropertyInfo0 { def mk[E, R](f: E => R): PropertyInfo0[E, R] = new PropertyInfo0(f) }
