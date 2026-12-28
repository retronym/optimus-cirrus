// Implementations of the macros that core uses from utils and breadcrumbs.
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

package optimus.utils {
  object StringTypingMacros {
    private def frame[X: Type](method: Expr[String], moduleSuffix: String)(using q: Quotes): Expr[String] = {
      import q.reflect.*
      val cls = TypeRepr.of[X].dealias.typeSymbol
      val name = method.valueOrAbort
      val static = cls.flags.is(Flags.JavaDefined) && cls.companionModule.methodMember(name).nonEmpty
      if (cls.methodMember(name).isEmpty && !static) report.errorAndAbort(s"Method $name not found in ${cls.fullName}")
      def binary(s: Symbol): String = {
        val simple = s.name.stripSuffix("$")
        if (s.owner.isPackageDef) s.owner.fullName.replace('.', '/') + "/" + simple else binary(s.owner) + "$" + simple
      }
      Expr(binary(cls) + moduleSuffix + "." + name)
    }
    def methodFrame[X: Type](method: Expr[String])(using Quotes): Expr[String] = frame[X](method, "")
    def objectMethodFrame[X: Type](method: Expr[String])(using Quotes): Expr[String] = frame[X](method, "$")
  }
}
