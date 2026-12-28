package optimus.platform.pickling
import scala.language.`3.4`

import scala.quoted.*

object FindPicklerMacro {
  def impl[T: Type](using q: Quotes): Expr[Pickler[T]] = {
    import q.reflect.*
    val tpe = TypeRepr.of[T].dealias
    if (tpe.typeArgs.isEmpty && !(tpe <:< TypeRepr.of[Enumeration#Value]))
      '{ Registry.unsafePicklerOfClass(${ Literal(ClassOfConstant(tpe)).asExprOf[Class[T]] }).asInstanceOf[Pickler[T]] }
    else {
      val tag = Expr.summon[optimus.reflect.universe.TypeTag[T]].getOrElse(report.errorAndAbort(s"No TypeTag for ${tpe.show}"))
      '{ Registry.picklerOf[T](using $tag) }
    }
  }
}
