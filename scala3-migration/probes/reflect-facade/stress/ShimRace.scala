package optimus.t
import optimus.reflect.universe.*
import java.util.concurrent.*
import scala.jdk.CollectionConverters.*

/** The shim under load: threads read the same classes, in one order or in different ones, from an empty cache each round, and must get the answers that one thread gets.
  * The first round starts before anything else has used the shim, so its lazy vals are also initialised under load. */
object ShimRace:
  def main(a: Array[String]): Unit =
    val threads = a(1).toInt; val end = System.nanoTime + a(2).toLong * 1000000000L
    val root = java.nio.file.Paths.get(a(0))
    val names = scala.util.Using.resource(java.nio.file.Files.walk(root))(_.iterator.asScala.map(root.relativize(_).toString).filter(_.endsWith(".class")).toList)
      .map(_.stripSuffix(".class").replace('/', '.')).filter(n => n.count(_ == '$') <= 1 && !n.contains("anon")).sorted
    val classes = names.flatMap(n => try Some(Class.forName(n, false, getClass.getClassLoader)) catch case _: LinkageError => None)
    def read(c: Class[?]): String =
      try
        val s = runtimeMirror(getClass.getClassLoader).classSymbol(c); val t = s.toType
        val members = t.members.toList.map(m => s"${m.name}: ${m.typeSignature} ${m.annotations.size}").sorted
        t <:< definitions.AnyRefTpe; t =:= typeOf[Option[Int]] // no part of the answer: these belong to the first round's cache
        s"${s.fullName} ${t.baseClasses.map(_.fullName)} ${t.erasure} $members"
      catch case e: Throwable => e.getClass.getName
    def forget() = for f <- List("contexts", "mirrors"); m <- caches(f) do m.clear()
    val pool = Executors.newFixedThreadPool(threads)
    def round(i: Int) =
      val barrier = CyclicBarrier(threads)
      val fs = (1 to threads).toList.map(n => { val o = scala.util.Random(if i % 2 == 0 then i * 100 + n else i).shuffle(classes); pool.submit(() => { barrier.await(); o.map(c => c.getName -> read(c)) }) })
      try fs.map(_.get(2, TimeUnit.MINUTES)) catch case _: TimeoutException =>
        Thread.getAllStackTraces.asScala.filter(_._1.getName.startsWith("pool")).take(3).foreach((t, s) => println(s"$t\n  ${s.take(12).mkString("\n  ")}"))
        println("deadlock"); sys.exit(2)
    val first = round(0); forget()
    val start = System.nanoTime; val expected = classes.map(c => c.getName -> read(c)).toMap; val alone = (System.nanoTime - start) / 1000000
    var rounds, bad = 0; var changed = Set[String](); var together = Long.MaxValue
    def check(r: List[List[(String, String)]]) = { rounds += 1; val d = r.flatten.collect { case (n, s) if expected(n) != s => n }.toSet; if d.nonEmpty then { bad += 1; changed ++= d } }
    check(first)
    while System.nanoTime < end do { forget(); val s = System.nanoTime; val r = round(rounds); together = together min (System.nanoTime - s) / 1000000; check(r) }
    println(s"${classes.size} classes: $alone ms on one thread, at best $together ms on $threads threads that each read them all")
    println(s"$bad of $rounds rounds had answers that one thread does not get, for ${changed.size} classes"); changed.take(5).foreach(x => println("  " + x))
    sys.exit(if bad == 0 then 0 else 1)
  private def caches(name: String): List[java.util.Map[?, ?]] =
    for o <- List[AnyRef](optimus.reflect.universe, Mirror); f <- o.getClass.getDeclaredFields.toList if f.getName == name || f.getName.endsWith("$" + name) yield { f.setAccessible(true); f.get(o).asInstanceOf[java.util.Map[?, ?]] }
