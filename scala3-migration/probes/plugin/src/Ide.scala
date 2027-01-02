package probe
import dotty.tools.dotc.interactive.*
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.util.*
/** Does an IDE see what the plugin adds? args: source file, then compiler options. */
object Ide:
  def main(args: Array[String]): Unit =
    val driver = new InteractiveDriver(args.tail.toList)
    val path = java.nio.file.Paths.get(args.head).toAbsolutePath
    val text = java.nio.file.Files.readString(path)
    def show(ds: List[dotty.tools.dotc.reporting.Diagnostic]) = ds.map(d => s"${d.pos.line + 1}: ${d.message.linesIterator.take(3).mkString(" ")}").mkString("[", "; ", "]")
    println("diagnostics: " + show(driver.run(path.toUri, text)))
    def at(what: String, after: String) =
      given Context = driver.currentCtx
      val off = text.indexOf(what, text.indexOf(after)) + what.length - 1
      val pos = SourcePosition(driver.openedFiles(path.toUri), Spans.Span(off))
      Interactive.pathTo(driver.openedTrees(path.toUri), pos).headOption.foreach { t =>
        println(s"hover `$what`: ${t.tpe.widen.show}, defined at line ${t.symbol.sourcePos.line + 1} column ${t.symbol.sourcePos.column + 1}") }
    at("words", "val p ="); at("Doc", "val d ="); at("words", "asNode(d")
    println("after an edit: " + show(driver.run(path.toUri, text.replace("val p = Doc.words", "val p: Int = Doc.words"))))
