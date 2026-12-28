package optimus.t
import optimus.reflect.universe.*

object Internal {
  type IType = Type
  def constructorToJava(m: Mirror, c: MethodSymbol): java.lang.reflect.Constructor[?] = {
    val jru = optimus.reflect.universe.asInstanceOf[optimus.reflect.JavaUniverse]
    m.asInstanceOf[jru.JavaMirror].constructorToJava(c.asInstanceOf[jru.MethodSymbol])
  }
}
