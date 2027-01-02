import tastyquery.Contexts.*, tastyquery.Symbols.*, tastyquery.jdk.ClasspathLoaders
import java.nio.file.*, java.net.URI
@main def Q(): Unit =
  val t0 = System.nanoTime
  val cp = System.getProperty("java.class.path").split(":").toList.map(Paths.get(_)).filter(Files.exists(_))
  val jrt = FileSystems.getFileSystem(URI.create("jrt:/")).getPath("modules", "java.base")
  given ctx: Context = Context.initialize(ClasspathLoaders.read(jrt :: cp))
  val c = ctx.findStaticClass("u.Foo")
  println(s"case=${c.isCaseClass} parents=${c.parents.map(_.showBasic)}")
  for case s: TermSymbol <- c.declarations if Set("n","xs","as","m")(s.name.toString) do println(s"${s.name}: ${s.declaredType.showBasic}")
  println(s"sealed children: ${ctx.findStaticClass("u.S").sealedChildren.map(_.name)}")
  println(s"${(System.nanoTime - t0) / 1000000} ms")
