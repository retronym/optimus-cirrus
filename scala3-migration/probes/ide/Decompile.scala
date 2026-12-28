import org.jetbrains.plugins.scala.tasty.reader.TastyImpl
import java.nio.file.*
// What IntelliJ shows, and indexes, for a class that comes from a jar.
object Decompile { def main(a: Array[String]): Unit = for (f <- a) new TastyImpl().read(Files.readAllBytes(Path.of(f))) match {
  case Some((src, text, _)) => println(s"// $src\n$text")
  case None => println(s"$f: unreadable") } }
