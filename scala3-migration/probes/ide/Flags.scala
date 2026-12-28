import dotty.tools.dotc.{Driver, core, interfaces, reporting}
import java.nio.file.{Files, Path, Paths}

/** Compiles each case of flags/cases.txt with its flags and compares the outcome (ok, warn, error) with the expected one.
  * One JVM runs them all, because nearly all of a case's time would otherwise be JVM startup. */
object Flags {
  def main(args: Array[String]): Unit = {
    val work = Paths.get(args(1))
    for ((line, i) <- Files.readString(Paths.get(args(0))).linesIterator.filterNot(l => l.isBlank || l.startsWith("#")).toList.zipWithIndex) {
      val Array(name, flags, expected, code) = line.split("\\|", 4)
      val dir = Files.createDirectories(work.resolve(s"$i/out"))
      val sources = code.replace("\\n", "\n").split(" %% ").toList.zipWithIndex.map { case (text, j) =>
        Files.writeString(dir.resolveSibling(s"F$j.scala"), text + "\n").toString }
      val reporter = new reporting.StoreReporter(null)
      val options = Array("-usejavacp", "-color:never", "-d", dir.toString) ++ flags.split(" ").filter(_.nonEmpty) ++ sources
      new Driver().process(options, reporter, null: interfaces.CompilerCallback)
      val messages = reporter.pendingMessages(using core.Contexts.NoContext)
      val got = if (reporter.hasErrors) "error" else if (messages.exists(_.level >= interfaces.Diagnostic.WARNING)) "warn" else "ok"
      val first = messages.sortBy(-_.level).headOption.fold("")(_.message.linesIterator.next().take(110))
      println(f"${if (got == expected) "PASS" else "DIFF"} $name%-48s expected $expected%-6s got $got%-6s $first")
    }
  }
}
