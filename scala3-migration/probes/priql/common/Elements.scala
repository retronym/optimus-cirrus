package optimus.platform.relational.tree
// Cut-down runtime model. Constructor signatures follow core/.../relational/tree so the real 2.13 reifier compiles against it.
object BinaryExpressionType extends Enumeration {
  type BinaryExpressionType = Value
  val EQ, NE, GT, GE, LT, LE, BOOLOR, BOOLAND, ITEM_IS_IN, PLUS, MINUS, MUL, DIV, MODULO = Value
}
final case class TypeInfo[T](classes: Seq[Class[_]], structural: Seq[String], typeParams: Seq[TypeInfo[_]]) {
  override def toString = {
    val c = classes.map(k => k.getName.stripPrefix("scala.").stripPrefix("java.lang.").stripPrefix("collection.immutable."))
    c.mkString("&") + (if (structural.isEmpty) "" else structural.mkString("{", ",", "}")) +
      (if (typeParams.isEmpty) "" else typeParams.mkString("[", ",", "]"))
  }
}
object TypeInfo extends TypeInfoImplicits {
  private def p[T](c: Class[_]) = new TypeInfo[T](Seq(c), Nil, Nil)
  implicit val BOOLEAN: TypeInfo[Boolean] = p(classOf[Boolean])
  implicit val INT: TypeInfo[Int] = p(classOf[Int])
  implicit val SHORT: TypeInfo[Short] = p(classOf[Short])
  implicit val DOUBLE: TypeInfo[Double] = p(classOf[Double])
  implicit val FLOAT: TypeInfo[Float] = p(classOf[Float])
  implicit val CHAR: TypeInfo[Char] = p(classOf[Char])
  implicit val BYTE: TypeInfo[Byte] = p(classOf[Byte])
  implicit val LONG: TypeInfo[Long] = p(classOf[Long])
  implicit val ANY: TypeInfo[Any] = p(classOf[Any])
  implicit val UNIT: TypeInfo[Unit] = p(classOf[scala.runtime.BoxedUnit])
  implicit val STRING: TypeInfo[String] = p(classOf[String])
  val noInfo: TypeInfo[_] = ANY
  def javaTypeInfo[T](c: Class[T]): TypeInfo[T] = p(c)
  def apply(c: Class[_], args: TypeInfo[_]*): TypeInfo[_] = new TypeInfo[Any](Seq(c), Nil, args)
  def make[T](classes: List[Class[_]], structural: List[String], args: List[TypeInfo[_]]): TypeInfo[T] =
    new TypeInfo[T](classes, structural, args)
}
final case class MethodPosition(posInfo: String)
object MethodPosition extends MethodPositionImplicits

sealed abstract class MemberDescriptor { def declaringType: TypeInfo[_]; def name: String; def metadata: Map[String, Any] }
class RuntimeFieldDescriptor(val declaringType: TypeInfo[_], val name: String, val fieldType: TypeInfo[_], val metadata: Map[String, Any] = Map.empty) extends MemberDescriptor
class RuntimeMethodDescriptor(val declaringType: TypeInfo[_], val name: String, val returnType: TypeInfo[_], val genericArgTypes: List[TypeInfo[_]] = Nil, val metadata: Map[String, Any] = Map.empty) extends MemberDescriptor
class RuntimeConstructorDescriptor(val declaringType: TypeInfo[_], val metadata: Map[String, Any] = Map.empty) extends MemberDescriptor { def name = "<init>" }

abstract class RelationElement(val rowTypeInfo: TypeInfo[_])
class ParameterElement(val name: String, t: TypeInfo[_]) extends RelationElement(t)
class ConstValueElement(val value: Any, t: TypeInfo[_]) extends RelationElement(t)
object ConstValueElement { def unapply(c: ConstValueElement) = Some((c.value, c.rowTypeInfo)) }
class LambdaElement(t: TypeInfo[_], val body: RelationElement, val parameters: Seq[ParameterElement]) extends RelationElement(t)
class BinaryExpressionElement(val op: BinaryExpressionType.Value, val left: RelationElement, val right: RelationElement, val method: RuntimeMethodDescriptor, t: TypeInfo[_]) extends RelationElement(t)
class MemberElement(val inst: RelationElement, val member: RuntimeFieldDescriptor) extends RelationElement(member.fieldType)
class FuncElement(val method: RuntimeMethodDescriptor, val arguments: List[RelationElement], val instance: RelationElement) extends RelationElement(method.returnType)
class NewElement(val ctor: RuntimeConstructorDescriptor, val arguments: List[RelationElement], val members: List[MemberDescriptor]) extends RelationElement(ctor.declaringType)
class ConditionalElement(val test: RelationElement, val ifTrue: RelationElement, val ifFalse: RelationElement, t: TypeInfo[_]) extends RelationElement(t)
class TypeIsElement(val element: RelationElement, val target: TypeInfo[_]) extends RelationElement(TypeInfo.BOOLEAN)
class UnaryExpressionElement(val element: RelationElement, val target: TypeInfo[_]) extends RelationElement(target)
class ExpressionListElement(val exprList: List[RelationElement], t: TypeInfo[_]) extends RelationElement(t)

object ElementFactory {
  import BinaryExpressionType._
  def constant(v: Any, t: TypeInfo[_]) = new ConstValueElement(v, t)
  def parameter(n: String, t: TypeInfo[_]) = new ParameterElement(n, t)
  def lambda(b: RelationElement, ps: Seq[ParameterElement]) = new LambdaElement(b.rowTypeInfo, b, ps)
  def andAlso(l: RelationElement, r: RelationElement) = new BinaryExpressionElement(BOOLAND, l, r, null, TypeInfo.BOOLEAN)
  def orElse(l: RelationElement, r: RelationElement) = new BinaryExpressionElement(BOOLOR, l, r, null, TypeInfo.BOOLEAN)
  def equal(l: RelationElement, r: RelationElement) = new BinaryExpressionElement(EQ, l, r, null, TypeInfo.BOOLEAN)
  def makeBinary(op: Value, l: RelationElement, r: RelationElement) = new BinaryExpressionElement(op, l, r, null, TypeInfo.BOOLEAN)
  def makeBinary(op: Value, l: RelationElement, r: RelationElement, m: RuntimeMethodDescriptor) = new BinaryExpressionElement(op, l, r, m, m.returnType)
  def makeMemberAccess(i: RelationElement, m: RuntimeFieldDescriptor) = new MemberElement(i, m)
  def makeNew(c: RuntimeConstructorDescriptor, a: List[RelationElement], m: List[MemberDescriptor]) = new NewElement(c, a, m)
  def condition(c: RelationElement, a: RelationElement, b: RelationElement, t: TypeInfo[_]) = new ConditionalElement(c, a, b, t)
  def call(i: RelationElement, m: RuntimeMethodDescriptor, a: List[RelationElement]) = new FuncElement(m, a, i)
  def convert(e: RelationElement, t: TypeInfo[_]) = new UnaryExpressionElement(e, t)
  def typeIs(e: RelationElement, t: TypeInfo[_]) = new TypeIsElement(e, t)
}

/** Canonical text form: parameters are alpha-renamed, everything else (types, descriptors, metadata) is kept. */
class Printer {
  private val names = new java.util.IdentityHashMap[ParameterElement, String]
  val rawNames = new scala.collection.mutable.ListBuffer[String]
  def apply(e: RelationElement, ind: String = ""): String = {
    val i = ind + "  "
    def md(m: MemberDescriptor) = if (m.metadata.isEmpty) "" else m.metadata.toSeq.sortBy(_._1).map { case (k, v) => s"$k=$v" }.mkString(" {", ",", "}")
    ind + (e match {
      case null => "null"
      case p: ParameterElement => s"param ${names.get(p)}"
      case ConstValueElement(v, t) => s"const ${show(v)} : $t"
      case l: LambdaElement =>
        val ps = l.parameters.map { p => val n = s"p${names.size}"; names.put(p, n); rawNames += p.name; s"$n: ${p.rowTypeInfo}" }
        s"lambda (${ps.mkString(", ")}) : ${l.rowTypeInfo}\n" + apply(l.body, i)
      case b: BinaryExpressionElement =>
        val m = if (b.method == null) "" else s" [${b.method.declaringType}.${b.method.name}]"
        s"${b.op}$m : ${b.rowTypeInfo}\n${apply(b.left, i)}\n${apply(b.right, i)}"
      case m: MemberElement => s"member ${m.member.declaringType}.${m.member.name} : ${m.rowTypeInfo}${md(m.member)}\n${apply(m.inst, i)}"
      case f: FuncElement =>
        val ta = if (f.method.genericArgTypes.isEmpty) "" else f.method.genericArgTypes.mkString("<", ",", ">")
        s"call ${f.method.declaringType}.${f.method.name}$ta : ${f.rowTypeInfo}${md(f.method)}\n" + (f.instance :: f.arguments).map(apply(_, i)).mkString("\n")
      case n: NewElement => s"new ${n.ctor.declaringType}${n.members.map(_.name).mkString("(", ",", ")")}" + n.arguments.map("\n" + apply(_, i)).mkString
      case c: ConditionalElement => s"if : ${c.rowTypeInfo}\n${apply(c.test, i)}\n${apply(c.ifTrue, i)}\n${apply(c.ifFalse, i)}"
      case t: TypeIsElement => s"typeIs ${t.target}\n${apply(t.element, i)}"
      case u: UnaryExpressionElement => s"convert ${u.target}\n${apply(u.element, i)}"
      case l: ExpressionListElement => "args" + l.exprList.map("\n" + apply(_, i)).mkString
    })
  }
  private def show(v: Any): String = v match {
    case optimus.platform.relational.AsyncValueHolder(f) => show(f())
    case p: MethodPosition => "<pos>"
    case q: optimus.platform.Query[_] => s"<query ${q.op}>"
    case o: Ordering[_] => "<ordering>"
    case x: Product1[_] => x.toString
    case x => String.valueOf(x).replaceAll("@[0-9a-f]+|\\$\\$Lambda.*", "@")
  }
}
