package optimus.t
import optimus.reflect.universe._

/** The two things Optimus reaches past the public API for. */
object Internal {
  type IType = scala.reflect.internal.Types#Type
  def constructorToJava(m: Mirror, c: MethodSymbol): java.lang.reflect.Constructor[_] = {
    val jru = optimus.reflect.universe.asInstanceOf[scala.reflect.runtime.JavaUniverse]
    m.asInstanceOf[jru.JavaMirror].constructorToJava(c.asInstanceOf[jru.MethodSymbol])
  }
}
