package optimus.platform.relational
import optimus.platform.relational.tree._
object AbstractLambdaReifier {
  private[optimus] val ReifiedTarget = "REIFIED_TARGET"
  private[optimus] val OverloadSignature = "OVERLOAD_SIGNATURE"
}
object ElementFactoryEx {
  def andAlso(left: RelationElement, right: => RelationElement): RelationElement = {
    left match {
      case ConstValueElement(v: Boolean, _) =>
        if (!v) left else right
      case ConstValueElement(a: AsyncValueHolder[Boolean @unchecked], _) =>
        if (!a.evaluateSync) ElementFactory.constant(false, TypeInfo.BOOLEAN) else right
      case _ =>
        right match {
          case r @ ConstValueElement(v: Boolean, _) =>
            if (!v) r else left
          case ConstValueElement(a: AsyncValueHolder[Boolean @unchecked], _) =>
            if (!a.evaluateSync) ElementFactory.constant(false, TypeInfo.BOOLEAN) else left
          case r => ElementFactory.andAlso(left, r)
        }
    }
  }

  def orElse(left: RelationElement, right: => RelationElement): RelationElement = {
    left match {
      case ConstValueElement(v: Boolean, _) =>
        if (v) left else right
      case ConstValueElement(a: AsyncValueHolder[Boolean @unchecked], _) =>
        if (a.evaluateSync) ElementFactory.constant(true, TypeInfo.BOOLEAN) else right
      case _ =>
        right match {
          case r @ ConstValueElement(v: Boolean, _) =>
            if (v) r else left
          case ConstValueElement(a: AsyncValueHolder[Boolean @unchecked], _) =>
            if (a.evaluateSync) ElementFactory.constant(true, TypeInfo.BOOLEAN) else left
          case r => ElementFactory.orElse(left, r)
        }
    }
  }
}
