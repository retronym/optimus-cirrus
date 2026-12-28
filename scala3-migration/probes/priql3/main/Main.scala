package user
import java.util.IdentityHashMap
import optimus.platform._
import optimus.platform.relational.AsyncValueHolder
import optimus.platform.relational.tree._

/** Prints a query with its reified lambdas, with nothing in it that depends on the compiler's naming. */
class TreePrinter {
  private val names = new IdentityHashMap[ParameterElement, String]
  def apply(e: RelationElement, ind: String): String = {
    val i = ind + "  "
    def all(es: Seq[RelationElement]) = es.map(x => "\n" + apply(x, i)).mkString
    def md(m: MemberDescriptor) = if (m.metadata.isEmpty) "" else m.metadata.toSeq.sortBy(_._1).map { case (k, v) => s"$k=$v" }.mkString(" {", ",", "}")
    def ty(t: TypeInfo[_]) = if (t == null) "null" else tpe(t)
    ind + (e match {
      case null => "null"
      case p: ParameterElement => s"param ${names.get(p)}"
      case c: ConstValueElement => s"const ${show(c.value)} : ${ty(c.rowTypeInfo)}"
      case l: LambdaElement =>
        val ps = l.parameters.map { p => val n = s"p${names.size}"; names.put(p, n); s"$n: ${ty(p.rowTypeInfo)}" }
        s"lambda (${ps.mkString(", ")}) : ${ty(l.rowTypeInfo)}" + all(Seq(l.body))
      case b: BinaryExpressionElement => s"${b.op}${if (b.method == null) "" else s" [${ty(b.method.declaringType)}.${b.method.name}]"} : ${ty(b.rowTypeInfo)}" + all(Seq(b.left, b.right))
      case m: MemberElement => s"member ${if (m.member == null) m.memberName else s"${ty(m.member.declaringType)}.${m.member.name}${md(m.member)}"} : ${ty(m.rowTypeInfo)}" + all(Seq(m.instanceProvider))
      case f: FuncElement =>
        def lam(l: Option[LambdaElement]) = l.fold("\n" + i + "NOT REIFIED")(x => "\n" + apply(x, i))
        (f.callee match {
          case c: MethodCallee => s"call ${ty(c.method.declaringType)}.${c.method.name}${c.method.genericArgTypes.map(ty).mkString("<", ",", ">")}${md(c.method)} : ${ty(f.rowTypeInfo)}"
          case c: ScalaLambdaCallee[_, _] => s"function : ${ty(c.resType)}${lam(c.lambdaElement)}"
          case c: ScalaLambdaCallee2[_, _, _] => s"function2 : ${ty(c.resType)}${lam(c.lambdaElement)}"
          case c => s"${c.getClass.getSimpleName} ${c.name} : ${ty(c.resType)}"
        }) + all((if (f.instance == null) Nil else List(f.instance)) ++ Option(f.arguments).getOrElse(Nil))
      case n: NewElement => s"new ${ty(n.ctor.declaringType)}${n.members.map(_.name).mkString("(", ",", ")")}" + all(n.arguments)
      case c: ConditionalElement => s"if : ${ty(c.rowTypeInfo)}" + all(Seq(c.test, c.ifTrue, c.ifFalse))
      case t: TypeIsElement => s"typeIs ${ty(t.targetType)}" + all(Seq(t.element))
      case u: UnaryExpressionElement => s"${u.op} ${ty(u.rowTypeInfo)}" + all(Seq(u.element))
      case l: ExpressionListElement => "args" + all(l.exprList)
      case m: MethodElement => s"${m.methodCode} : ${ty(m.rowTypeInfo)}, key ${name(m.key)}" + m.methodArgs.map(a => "\n" + i + a.name + (if (a.param == null) " null" else ":\n" + apply(a.param, i + "  "))).mkString
      case p: ProviderRelation => s"provider ${p.getClass.getSimpleName} : ${ty(p.rowTypeInfo)}, key ${name(p.key)}"
      case o => s"?? ${o.getClass.getName}"
    })
  }
  private def name(k: Any) = if (k == null) "null" else k.getClass.getSimpleName.stripSuffix("$")
  def tpe(t: TypeInfo[_]): String = t.toString.replaceAll("\\$anon\\$\\d+", "\\$anon")
  private def show(v: Any): String = v match {
    case a: AsyncValueHolder[_] => show(a.evaluateSync)
    case _: MethodPosition => "<pos>"
    case q: Query[_] => "<query>"
    case _: Ordering[_] => "<ordering>"
    case t: TypeInfo[_] => tpe(t)
    case o: Option[_] => o.map(show).toString
    case (_: NodeFunction1[_, _], b) => s"(<node function>,${show(b)})"
    case s: Seq[_] => s.map(show).mkString("Seq(", ",", ")")
    case x: Product => x.toString.replaceAll("@[0-9a-f]+|\\$\\$Lambda.*", "@")
    case x => String.valueOf(x).replaceAll("@[0-9a-f]+|\\$\\$Lambda.*", "@")
  }
}

object Main {
  def value(x: Any): String = x match {
    case i: Iterable[_] if !i.isInstanceOf[Query[_]] => i.map(value).mkString("[", "; ", "]")
    case (a, b) => s"(${value(a)}, ${value(b)})"
    case q: Query[_] => "query " + value(q.execute)
    case d: Double => "%.10g".format(d)
    case o => String.valueOf(o)
  }
  def attempt(f: => String): String = try f catch { case t: Throwable => s"THROWS ${t.getClass.getName}: ${String.valueOf(t.getMessage).takeWhile(_ != '\n').replaceAll("@[0-9a-f]+", "@")}" + (if (sys.props.contains("trace")) Iterator.iterate(t)(_.getCause).takeWhile(_ != null).flatMap(c => c.toString +: c.getStackTrace.take(9).toSeq).toSeq.mkString("\n   ", "\n   ", "") else "") }

  @entersGraph def run(): Unit = {
    val base = Queries.all(4, Set("abc")).map { case (n, q) => (n, () => q) }
    for ((n, q) <- base ++ More.queries) println(s"### $n\n${attempt(new TreePrinter()(q().element, ""))}\n  => ${attempt(value(q()))}")
    for ((n, v) <- More.values ++ Pivots.queries) println(s"### value: $n\n  => ${attempt(value(v()))}")
  }
  def main(a: Array[String]): Unit = { EvaluationContext.initializeWithoutRuntime(); run() }
}
