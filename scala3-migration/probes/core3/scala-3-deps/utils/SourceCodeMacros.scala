package optimus.utils
import scala.language.`3.4`
import scala.quoted.*

object SourceCodeMacros {
  /** The code and its source text, without the braces around it or its indentation. */
  def codeString[X: Type](x: Expr[X])(using Quotes): Expr[(() => X, String)] = {
    import quotes.reflect.*
    val source = x.asTerm.pos.sourceCode.fold(x.show) { text =>
      val lines = text.replaceFirst("""^[\s\n]*\{[\s\n]*\n""", "").replaceFirst("""[\s\n]*\}$""", "").split("\n")
      val indent = lines.map(_.replaceFirst("\\S.*", "").length).min
      lines.map(_.substring(indent)).mkString("\n")
    }
    '{ (() => $x, ${ Expr(source) }) }
  }

  def codeBetweenComments(before: Expr[String], after: Expr[String])(using Quotes): Expr[String] = {
    import quotes.reflect.*
    val lines = Position.ofMacroExpansion.sourceFile.content.getOrElse(report.errorAndAbort("no source")).split('\n').toIndexedSeq
    def line(comment: String) = lines.indexWhere(_.contains("// " + comment)) match {
      case -1 => report.errorAndAbort(s"Can't find $comment")
      case i  => i
    }
    val (i1, i2) = (line(before.valueOrAbort), line(after.valueOrAbort))
    if (i2 <= i1) report.errorAndAbort(s"No lines between ${before.valueOrAbort} and ${after.valueOrAbort}")
    Expr((i1 + 1 until i2).map(lines(_).replaceFirst("^\\s+", "")).mkString("\n"))
  }
}
