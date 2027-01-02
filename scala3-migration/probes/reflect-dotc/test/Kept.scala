package optimus.t
import optimus.reflect.universe.*
import java.util.concurrent.*
import scala.jdk.CollectionConverters.*

/** Symbols and types kept from the first query, as a pickler registry keeps them, and used from other threads after much more was loaded. */
object Kept:
  def main(a: Array[String]): Unit =
    val root = java.nio.file.Paths.get(a(0))
    val names = scala.util.Using.resource(java.nio.file.Files.walk(root))(_.iterator.asScala.map(root.relativize(_).toString).filter(_.endsWith(".class")).toList)
      .map(_.stripSuffix(".class").replace('/', '.')).filterNot(_.contains("$")).sorted
    val classes = names.flatMap(n => try Some(Class.forName(n, false, getClass.getClassLoader)) catch case _: LinkageError => None)
    val m = runtimeMirror(getClass.getClassLoader)
    def answers(t: Type) = List(t.toString, t.typeSymbol.fullName, t.baseClasses.map(_.fullName), t.members.toList.map(x => s"${x.name}: ${x.typeSignature}").sorted, t <:< definitions.AnyRefTpe, t.erasure)
    val (early, late) = classes.splitAt(60)
    val kept = early.flatMap(c => try { val t = m.classSymbol(c).toType; Some(c -> (t, m.classSymbol(c), answers(t))) } catch case _: Throwable => None)
    val pool = Executors.newFixedThreadPool(8)
    val load = late.map(c => pool.submit(() => try answers(m.classSymbol(c).toType).size catch case _: Throwable => -1))
    val check = for _ <- 1 to 20; (c, (t, s, r)) <- kept yield pool.submit(() => answers(t) == r && m.classSymbol(c) == s && m.classSymbol(c).toType == t && (m.classSymbol(c).toType =:= t) && m.classSymbol(c).toType.hashCode == t.hashCode)
    val bad = check.count(f => try !f.get catch case e: ExecutionException => { println(e.getCause); true })
    println(s"${kept.size} types kept while ${load.map(_.get).count(_ > 0)} more classes loaded: $bad of ${check.size} checks from other threads differ"); pool.shutdown()
    // A second loader that sees more of the world has tables of its own.
    val dir = java.nio.file.Files.createTempDirectory("kept"); val other = runtimeMirror(new java.net.URLClassLoader(Array(dir.toUri.toURL), getClass.getClassLoader))
    val (x, y) = (m.staticClass("java.lang.String"), other.staticClass("java.lang.String"))
    println(s"String of two loaders: same symbol ${x == y}, =:= ${x.toType =:= y.toType}, <:< ${x.toType <:< y.toType}")
