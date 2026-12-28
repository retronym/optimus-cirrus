package optimus
package object reflect {
  val universe: scala.reflect.runtime.universe.type = scala.reflect.runtime.universe
  def currentMirror: universe.Mirror = universe.runtimeMirror(getClass.getClassLoader)
}
