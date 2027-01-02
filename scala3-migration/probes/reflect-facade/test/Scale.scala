package optimus.t
import optimus.reflect.universe._
import java.nio.file._
import java.util.concurrent._
import scala.jdk.CollectionConverters._

// Reads every class under a directory through the facade, and prints its members for comparison.
object Scale {
  def heap(): Long = { for (_ <- 1 to 4) { System.gc(); Thread.sleep(50) }; val r = Runtime.getRuntime; (r.totalMemory - r.freeMemory) >> 20 }
  def describe(c: Class[_], m: Mirror): String =
    try {
      val s = m.classSymbol(c); val t = s.toType
      def own(x: Symbol) = x.owner == s && !x.name.decodedName.toString.contains("$")
      s"${s.fullName} ${s.isTrait} ${s.isCaseClass} ${t.baseClasses.map(_.fullName).mkString("<", ",", ">")} " +
        t.decls.toList.filter(own).map { x => (if (x.isMethod) "def " else if (x.isType) "type " else "val ") + x.name.toString + (if (x.isMethod && !x.isConstructor) ": " + x.asMethod.returnType.typeSymbol.fullName else "") }.sorted.mkString("; ")
    } catch { case e: Throwable => "FAILS " + e.getClass.getSimpleName + " " + String.valueOf(e.getMessage).takeWhile(_ != '\n').take(100) }
  /** One line for each member, so that a flag the facade never sets shows up. */
  def flags(c: Class[_], m: Mirror): String = {
    val s = m.classSymbol(c)
    def of(x: Symbol) = s"abstract=${x.isAbstract} final=${x.isFinal} private=${x.isPrivate} protected=${x.isProtected} public=${x.isPublic} implicit=${x.isImplicit} static=${x.isStatic}"
    (s"FLAGS ${c.getName} : class ${of(s)}" +: s.toType.decls.toList.filter(x => x.owner == s && !x.name.decodedName.toString.contains("$"))
      .map(x => s"FLAGS ${c.getName} ${if (x.isMethod) "def" else if (x.isType) "type" else "val"} ${x.name.toString.trim} : ${of(x)}").sorted).mkString("\n")
  }
  def main(a: Array[String]): Unit = {
    val root = Paths.get(a(0)); val threads = a(1).toInt
    val names = Files.walk(root).iterator.asScala.map(p => root.relativize(p).toString).filter(_.endsWith(".class")).map(_.stripSuffix(".class").replace('/', '.')).filterNot(_.matches(".*\\$(\\$anon.*|anon.*|[0-9].*|macro.*)")).toList.sorted
    val all = names.toSet
    // An object with no companion class still has a class file of static forwarders, which has no Scala symbol.
    def forwardersOnly(c: Class[_]) = c.getDeclaredConstructors.isEmpty && !c.isInterface
    val skipped = new java.util.TreeMap[String, String]
    val cs = names.flatMap(n => try { val c = Class.forName(n, false, getClass.getClassLoader); c.getDeclaringClass; if (c.isAnonymousClass || c.isLocalClass || c.isSynthetic) None else if (!n.endsWith("$") && all(n + "$") && forwardersOnly(c)) None else Some(c) } catch { case e: Throwable => skipped.put(n, e.toString.takeWhile(_ != '\n').take(150)); None })
    if (threads == 1) skipped.forEach((n, e) => println(s"SKIPPED $n $e"))
    val h0 = heap(); val t0 = System.nanoTime
    val m = runtimeMirror(getClass.getClassLoader); m.classSymbol(classOf[String]).toType.baseClasses
    val t1 = System.nanoTime
    describe(cs.head, m); val t2 = System.nanoTime
    val ex = Executors.newFixedThreadPool(threads)
    val fs = cs.map(c => ex.submit(new Callable[String] { def call() = c.getName + " => " + describe(c, m) }))
    val out = fs.map(_.get(100, TimeUnit.SECONDS)); ex.shutdown()
    val t3 = System.nanoTime
    out.foreach(println)
    if (a.length > 2) cs.foreach(c => println(try flags(c, m) catch { case _: Throwable => s"FLAGS ${c.getName} : fails" }))
    val h1 = heap()
    System.err.println(s"$threads threads: start ${(t1 - t0) / 1000000} ms, first class ${(t2 - t1) / 1000000} ms, ${cs.size} classes ${(t3 - t2) / 1000000} ms, heap +${h1 - h0} MB, ${out.count(_.contains("=> FAILS"))} failed")
    if (m eq null) println(m)
  }
}
