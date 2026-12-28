package optimus.platform.relational.tree
import scala.language.`3.4`

import scala.quoted.*

object MethodPositionMacro {
  def impl(using q: Quotes): Expr[MethodPosition] = {
    import q.reflect.*
    val p = Position.ofMacroExpansion
    val path = p.sourceFile.path.replace("\\", "/").split("src/").last
    '{ new MethodPosition(${ Expr(s"source-$path,line-${p.startLine + 1},offset=${p.start},column=${p.startColumn + 1}") }) }
  }
}
