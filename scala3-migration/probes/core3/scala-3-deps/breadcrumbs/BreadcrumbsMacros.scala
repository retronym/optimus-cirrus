// Implementations of the macros in breadcrumbs.
// The import lets quotes nest: the 3.0-migration rules for implicits report the nested Quotes as ambiguous.
import scala.language.`3.4`
import scala.quoted.*

package optimus.breadcrumbs {
  object SourceLocationMacro {
    def impl(using q: Quotes): Expr[BreadcrumbsSendLimit.PublishLocation] = {
      import q.reflect.*
      val p = Position.ofMacroExpansion
      '{ BreadcrumbsSendLimit.PublishLocation(${ Expr(p.sourceFile.name) }, ${ Expr(p.startLine + 1) }, ${ Expr(p.startColumn + 1) }) }
    }
  }
}

package optimus.breadcrumbs {
  object BreadcrumbRegistrationMacro {
    inline def trackingNodeID: ChainedID = ${ trackingNodeIDImpl }

    // EvaluationContext is in core, which depends on this module, so the names can only be looked up at the call site
    def trackingNodeIDImpl(using q: Quotes): Expr[ChainedID] = {
      import q.reflect.*
      val stack = Select.unique(Ref(Symbol.requiredModule("optimus.platform.EvaluationContext")), "scenarioStack")
      Select.unique(stack, "getTrackingNodeID").asExprOf[ChainedID]
    }
  }
}
