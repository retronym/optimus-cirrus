package optimus.t
import optimus.reflect.universe._
import java.nio.file._
import scala.jdk.CollectionConverters._

/** What a program pays for the shim: the first answer, then every member of some hundreds of classes, then the same again, and what stays in memory. */
object Cost {
  def heap(): Long = { for (_ <- 1 to 4) { System.gc(); Thread.sleep(30) }; val r = Runtime.getRuntime; (r.totalMemory - r.freeMemory) >> 10 }
  def metaspace(): Long = java.lang.management.ManagementFactory.getMemoryPoolMXBeans.asScala.filter(p => p.getName == "Metaspace" || p.getName == "Compressed Class Space").map(_.getUsage.getUsed).sum >> 10
  def loaded(): Int = java.lang.management.ManagementFactory.getClassLoadingMXBean.getLoadedClassCount
  def read(c: Class[_], m: Mirror): Int =
    try { val t = m.classSymbol(c).toType; t.members.toList.map(x => x.typeSignature.toString.length + x.annotations.size).sum + t.baseClasses.size + (if (t <:< definitions.AnyRefTpe) 1 else 0) }
    catch { case _: Throwable => -1 }
  def main(a: Array[String]): Unit = {
    val root = Paths.get(a(0)); val n = a(1).toInt
    val names = Files.walk(root).iterator.asScala.map(p => root.relativize(p).toString).filter(_.endsWith(".class")).map(_.stripSuffix(".class").replace('/', '.')).filterNot(_.matches(".*\\$(\\$?anon.*|[0-9].*|macro.*|mc.*)")).toList.sorted
    val classes = names.flatMap(x => try { val c = Class.forName(x, false, getClass.getClassLoader); if (c.isAnonymousClass || c.isLocalClass) None else Some(c) } catch { case _: Throwable => None })
    val step = math.max(1, classes.size / n); val cs = classes.indices.by(step).map(classes).take(n)
    val h0 = heap(); val m0 = metaspace(); val l0 = loaded()
    val t0 = System.nanoTime
    if (!(typeOf[Option[Int]] <:< typeOf[Iterable[Any]]) && typeOf[Option[Int]] <:< typeOf[Option[Any]]) () else sys.error("wrong")
    val t1 = System.nanoTime
    val m = runtimeMirror(getClass.getClassLoader); val r1 = cs.map(read(_, m)); val t2 = System.nanoTime
    val r2 = cs.map(read(_, m)); val t3 = System.nanoTime
    val h1 = heap(); if (r1 != r2) println("CHANGED")
    println(s"${(t1 - t0) / 1000000} ${(t2 - t1) / 1000000} ${(t3 - t2) / 1000000} ${h1 - h0} ${metaspace() - m0} ${loaded() - l0} ${cs.size} ${r1.count(_ < 0)}")
    if (m eq null) println(m)
  }
}
