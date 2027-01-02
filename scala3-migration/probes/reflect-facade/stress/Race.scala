package optimus.t
import tastyquery.{Contexts as tc, Names as tn, Symbols as ts, Classpaths as cp}
import java.nio.file.*
import java.util.concurrent.*
import scala.jdk.CollectionConverters.*

/** tasty-query alone: threads load all of core's classes in different orders, in a fresh context each round.
  * With "lock", one lock covers every query. A single-threaded round gives the expected failures. */
object Race:
  def main(a: Array[String]): Unit =
    val mods = scala.util.Using.resource(Files.list(FileSystems.getFileSystem(java.net.URI.create("jrt:/")).getPath("modules")))(_.iterator.asScala.toList)
    val paths = mods ++ System.getProperty("java.class.path").split(":").toList.map(Paths.get(_)).filter(Files.exists(_))
    val classpath: cp.Classpath = if a(0) == "own" then tastyquery.jdk.ClasspathLoaders.read(paths) else optimus.reflect.LazyClasspath.read(paths)
    val threads = a(1).toInt; val locked = a(2) == "lock"; val end = System.nanoTime + a(3).toLong * 1000000000L
    val names = for p <- classpath.flatMap(_.listAllPackages()) if p.dotSeparatedName.startsWith("optimus."); c <- p.listAllClassDatas()
      if c.binaryName.count(_ == '$') <= 2 && !c.binaryName.contains("$$") && !c.binaryName.contains("anon") yield (p.dotSeparatedName, c.binaryName)
    def query(pkg: String, n: String)(using ctx: tc.Context): Option[String] =
      try
        val module = n.endsWith("$"); val parts = n.stripSuffix("$").split('$').toList
        def types(s: String, m: Boolean) = if m then List(tn.moduleClassName(s)) else List(tn.typeName(s), tn.moduleClassName(s))
        val tops = types(parts.head, module && parts.size == 1).flatMap(ctx.findPackage(pkg).getDecl(_)).collect { case c: ts.ClassSymbol => c }
        val found = if parts.size == 1 then tops else tops.flatMap(o => types(parts(1), module).flatMap(o.getDecl(_))).collect { case c: ts.ClassSymbol => c }
        found.foreach(_.linearization); if found.isEmpty then Some(s"$n: not found") else None
      catch case e: Throwable => Some(s"$n: ${e.getClass.getSimpleName}")
    def all(ctx: tc.Context, order: List[(String, String)]) = order.flatMap((p, n) => if locked then ctx.synchronized(query(p, n)(using ctx)) else query(p, n)(using ctx))
    val expected = all(tc.Context.initialize(classpath), names).toSet
    val pool = Executors.newFixedThreadPool(threads); var rounds, bad = 0; val seen = collection.mutable.Set[String]()
    while System.nanoTime < end do
      val ctx = tc.Context.initialize(classpath)
      val fs = (1 to threads).toList.map(i => { val o = new scala.util.Random(rounds * 100 + i).shuffle(names); pool.submit(() => all(ctx, o)) })
      val r = fs.flatMap(_.get).toSet -- expected
      rounds += 1; if r.nonEmpty then { bad += 1; seen ++= r }
    pool.shutdown()
    println(s"${a(0)} loader, $threads threads, ${a(2)}: $bad of $rounds rounds over ${names.size} classes had answers that one thread does not get"); seen.take(5).foreach(x => println("  " + x))
