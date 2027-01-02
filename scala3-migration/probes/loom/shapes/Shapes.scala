package shapes
trait PlainSam { def run(x: Int): Int }
class Shapes(val k: Int) {
  def f(x: Int): Int = x + k
  def fs(s: String): String = s + k
  def intToString(g: Int => String): String = g(1)
  def ints(g: Int => Int): Int = g(1)
  def strs(g: String => String): String = g("")
  def name(a: => Int): Int = a
  def sam(p: PlainSam): Int = p.run(1)
  def boxed: String = intToString(x => "s" + x + k)
  def boxedStatic: String = intToString(x => "s" + x)
  def eta: Int = ints(x => f(x))
  def etaRef: String = strs(s => fs(s))
  def etaBlock: Int = ints { x => println("a"); f(x) }
  def byName: Int = name(f(1))
  def byNameNoArgs: Int = name(k)
  def plainSam: Int = sam(x => x + k)
}
class EtaVal(g: Int => Int) {
  def ints(g: Int => Int): Int = g(1)
  def etaVal: Int = ints(x => g(x))
}
class Naming(val k: Int) {
  def i(g: Int => Int): Int = g(1)
  def s(g: Int => String): String = g(1)
  def mixed: String = { val n = i(x => x + k); s(x => "a" + x + k) + n + s(x => "b" + x + k) }
  def nested: String = s(x => s(y => "c" + x + y + k))
  def viaVal: Int = { val r = i(x => x * k); r }
  def viaFunVal: Int = { val f = (x: Int) => x * k; i(f) }
  def viaLocalDef: Int = { def g(x: Int) = i(y => x * y + k); g(1) }
}
