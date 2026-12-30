import java.io.PrintWriter
import java.nio.file.{FileSystems, Files, Path}
import java.net.URI
import tastyquery.Contexts.*
import tastyquery.Symbols.*
import tastyquery.Traversers.TreeTraverser
import tastyquery.Trees.*
import tastyquery.Types.*
import tastyquery.SourcePosition
import tastyquery.jdk.ClasspathLoaders
import scala.util.control.NonFatal

/** TastyImplicits <class path> <output>=<directory>...: writes every implicit that Scala 3 inserted in the classes of
 *  each directory, read from their TASTy files. The format is that of ImplicitDump. */
object TastyImplicits:
  def main(args: Array[String]): Unit =
    val jobs = args.toList.tail.map(_.split("=", 2)).map(a => (a(0), Path.of(a(1))))
    val paths = (jobs.map(_._2) ++ args(0).split(":").filter(_.nonEmpty).map(Path.of(_))).distinct.filter(Files.exists(_))
    val jdk = Files.list(FileSystems.getFileSystem(URI.create("jrt:/")).getPath("modules")).toArray.toList.map(_.asInstanceOf[Path])
      .filter(m => Set("java.base", "java.sql", "java.xml", "java.desktop", "java.logging", "java.management", "java.naming", "java.net.http", "jdk.unsupported", "jdk.management", "jdk.httpserver", "java.compiler", "jdk.compiler", "java.prefs", "java.security.jgss", "jdk.jfr", "java.datatransfer", "java.instrument", "java.rmi", "java.scripting", "java.transaction.xa", "jdk.attach", "jdk.net", "jdk.internal.jvmstat")(m.getFileName.toString))
    val entries = ClasspathLoaders.read(paths ++ jdk)
    given ctx: Context = Context.initialize(entries)
    for ((name, dir), i) <- jobs.zipWithIndex do
      val out = new PrintWriter(name)
      val dump = Dump(out)
      val syms = ctx.findSymbolsByClasspathEntry(entries(paths.indexOf(dir))).toList
      for s <- syms; t <- s.tree do dump.traverse(t)
      out.close()
      println(s"${dir.getFileName}: ${syms.size} symbols, ${dump.events} implicits, ${dump.failures.size} unreadable")
      dump.failures.groupBy(identity).toList.sortBy(-_._2.size).take(5).foreach((m, x) => println(s"  ${x.size} $m"))

class Dump(out: PrintWriter)(using Context) extends TreeTraverser:
  var events = 0
  var failures: List[String] = Nil
  private var inlinedIn: Option[String] = None

  private def clean(s: String) = s.replace("$.", ".").stripSuffix("$").replace(".package.", ".package.")
  private def symName(s: Symbol): String =
    if s.owner != null && (s.owner.isClass || s.owner.isPackage) then clean(s.owner.displayFullName) + "." + clean(s.name.toString) else clean(s.name.toString)

  private def tpe(t: TypeOrWildcard): String = t match
    case w: WildcardTypeArg => "_"
    case t: Type => t.dealias match
      case a: AppliedType => tpe(a.tycon) + a.args.map(tpe).mkString("[", ", ", "]")
      case r: TypeRef     => r.optSymbol match
        case Some(s) if s.isClass || s.owner.isClass && !s.isInstanceOf[ClassTypeParamSymbol] => clean(s.displayFullName)
        case _ => r.name.toString
      case r: TermRef     => tpe(r.underlying)
      case s: SingletonType => s match
        case c: ConstantType => tpe(c.underlying)
        case th: ThisType    => tpe(th.underlying)
        case o               => o.getClass.getSimpleName
      case a: AndType     => tpe(a.first) + " & " + tpe(a.second)
      case o: OrType      => tpe(o.first) + " | " + tpe(o.second)
      case r: RefinedType => tpe(r.parent)
      case a: AnnotatedType => tpe(a.typ)
      case b: ByNameType  => tpe(b.resultType)
      case l: TypeLambda  => l.paramNames.mkString("[", ", ", "] => ") + tpe(l.resultType.asInstanceOf[Type])
      case p: TypeParamRef => p.paramName.toString
      case n: NothingType => "scala.Nothing"
      case n: AnyKindType => "scala.AnyKind"
      case o              => o.getClass.getSimpleName

  private val tagLike = Set("scala.reflect.ClassTag", "scala.reflect.ClassManifestFactory", "scala.reflect.ManifestFactory", "scala.reflect.Manifest")
  private def core(t: Tree): Tree = t match
    case Apply(f, _)     => core(f)
    case TypeApply(f, _) => core(f)
    case Typed(e, _)     => core(e)
    case o               => o
  private def render(t: Tree, types: Boolean): String = t match
    case t: TermTree if core(t).match { case r: TermReferenceTree => r.symbol.owner != null && tagLike(clean(r.symbol.owner.displayFullName)); case _ => false } =>
      "tag" + (if types then widen(t).collect { case ty: Type => ty.dealias }.collect { case a: AppliedType => tpe(a.args.head) }.getOrElse("").mkString("[", "", "]") else "")
    case TypeApply(s: Select, List(a)) if s.symbol.name.toString == "materialize" && clean(s.symbol.owner.displayFullName).endsWith("TypeTag") => "typetag" + (if types then s"[${tpe(a.toType)}]" else "")
    case Apply(f @ TypeApply(s: Select, _), _) if s.symbol.name.toString == "materialize" && clean(s.symbol.owner.displayFullName).endsWith("TypeTag") => render(f, types)
    case Apply(f, as)     => render(f, types) + as.map(render(_, types)).mkString("(", ", ", ")")
    case TypeApply(f, as) => render(f, types) + (if types then as.map(a => tpe(a.toType)).mkString("[", ", ", "]") else "")
    case s @ Select(q, _) => prefix(q, types) + symName(s.symbol)
    case i: Ident         => symName(i.symbol)
    case _: This          => "this"
    case Typed(e, _)      => render(e, types)
    case Block(List(d: DefDef), _: Lambda) => "fn " + d.rhs.fold("")(render(_, types))
    case Block(_, e)      => render(e, types)
    case i: Inlined       => "inlined"
    case _: Literal       => "literal"
    case n: NamedArg      => render(n.arg, types)
    case o                => o.getClass.getSimpleName
  private def prefix(q: Tree, types: Boolean): String = q match
    case _: This | _: Super => ""
    case r: TermReferenceTree if r.symbol.isPackage || r.symbol.isTerm && r.symbol.asTerm.isModuleVal => ""
    case _ => "{" + render(q, types) + "}"
  private def callee(t: Tree): String = core(t) match
    case Select(n: New, _) => "new " + (n.tpt.toType.dealias match { case a: AppliedType => tpe(a.tycon); case o => tpe(o) }).split('.').last
    case r: TermReferenceTree => clean(r.symbol.name.toString)
    case o => o.getClass.getSimpleName

  private def widen(t: TermTree): Option[TypeOrMethodic] = t.tpe match
    case r: TermRef           => Some(r.underlyingOrMethodic)
    case o: TypeOrMethodic    => Some(o)
    case _                    => None
  // Scala 3 types `1: Long` as a call of Int.int2long, where 2.13 has no conversion.
  private def widening(s: Symbol) = Set("scala.Byte", "scala.Short", "scala.Char", "scala.Int", "scala.Long", "scala.Float")(clean(s.owner.displayFullName))
  private def failed(e: Throwable): String = { failures ::= s"${e.getClass.getSimpleName} ${e.getMessage}".take(160); "" }
  private def inserted(p: SourcePosition) = p.isUnknown || p.isZeroExtent || p.isSynthetic

  private def event(p: SourcePosition, start: Int, end: Int, line: Int, kind: String, name: String, value: Boolean => String): Unit =
    if !p.isUnknown && inlinedIn.forall(_ == p.sourceFile.path) then
      events += 1
      out.println(List(p.sourceFile.path, line + 1, start, end, kind, name, value(false), value(true)).mkString("\t"))

  override def traverse(t: Tree): Unit = t match
    case a @ Apply(f, args) =>
      val kind =
        try
          val m = widen(f).collect { case m: MethodType => m }
          core(f) match
            case _ if args.nonEmpty && m.exists(x => x.isImplicit || x.isContextual) && args.forall(x => inserted(x.pos)) => "arg"
            case r: TermReferenceTree if args.sizeIs == 1 && r.symbol.isTerm && r.symbol.asTerm.isImplicit && r.symbol.asTerm.isMethod && inserted(r.pos) && !widening(r.symbol) => "conv"
            case s @ Select(q, _) if args.sizeIs == 1 && s.symbol.name.toString == "apply" && clean(s.symbol.owner.displayFullName) == "scala.Conversion" && inserted(q.pos) => "conv"
            case _ => ""
        catch case NonFatal(e) => failed(e)
      try
        if kind == "arg" then event(f.pos, 0, f.pos.endOffset, f.pos.endLine, "arg", callee(f), ty => args.map(render(_, ty)).mkString("; "))
        if kind == "conv" then event(args.head.pos, args.head.pos.startOffset, args.head.pos.endOffset, args.head.pos.endLine, "conv", "", render(f, _))
      catch case NonFatal(e) => failed(e)
      if kind != "conv" then traverse(f)
      if kind != "arg" then args.foreach(traverse)
    case i: Inlined =>
      val saved = inlinedIn
      if saved.isEmpty then inlinedIn = Some(i.pos.sourceFile.path)
      super.traverse(i)
      inlinedIn = saved
    case _: TypeTree => ()
    case _ => super.traverse(t)
