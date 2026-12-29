package optimus.tools.scalacplugins.entity

import java.io.PrintWriter
import scala.reflect.internal.util.{CodeAction, Position, TextEdit}
import scala.tools.nsc.{Global, Phase}
import scala.tools.nsc.Reporting.WarningCategory
import scala.tools.nsc.plugins.{Plugin, PluginComponent}

/**
 * Reports 2.13 code that Scala 3 rejects or runs differently, where scalac itself says nothing.
 *
 * -P:s3lint:serial:<file> lists the Serializable classes that lack a version, for SerialVersionUIDs to annotate.
 * -P:s3lint:resolved:<file> also writes what every reference and implicit resolved to. Comparing that file between two
 * -Xsource-features settings shows where Scala 3's resolution rules pick something else.
 */
class Scala3LintPlugin(val global: Global) extends Plugin {
  import global._
  import definitions._
  import Scala3MigrationMessages._

  val name = "s3lint"
  val description = "finds 2.13 code that changes meaning in Scala 3"
  private var resolvedFile: Option[String] = None
  private var serialFile: Option[PrintWriter] = None
  override def init(options: List[String], error: String => Unit): Boolean = {
    options.foreach {
      case s"resolved:$f" => resolvedFile = Some(f)
      case s"serial:$f"   => serialFile = Some(new PrintWriter(f))
      case o              => error(s"unknown option $o")
    }
    analyzer.addAnalyzerPlugin(NumericLubs)
    true
  }
  override val optionsHelp = Some("  -P:s3lint:resolved:<file>   write what each reference resolved to")
  val components: List[PluginComponent] = List(SyntaxComponent, Component)

  /** The operands whose numeric type was changed to match the others. */
  private case class Widened(operands: List[Tree])

  private object SyntheticWidening {
    // `i` typed as Double becomes `i.toDouble` with the position of `i`; code written by hand has a longer position.
    def unapply(t: Tree): Option[Tree] = t match {
      case Select(q, n)
          if q.tpe != null && t.tpe != null && isNumericValueType(q.tpe) && isNumericValueType(t.tpe.finalResultType) &&
            n.startsWith("to") && q.pos.isDefined && t.pos.isDefined && t.pos.start == q.pos.start && t.pos.end == q.pos.end =>
        Some(q)
      case Block(_, SyntheticWidening(q)) => Some(q)
      case _                              => None
    }
  }
  private def isNumericValueType(t: Type) = isNumericValueClass(t.widen.typeSymbol)

  /**
   * Only the typer knows whether a type was expected from outside, in which case both compilers convert, or was computed
   * from the operands, in which case only Scala 2 does.
   */
  private object NumericLubs extends analyzer.AnalyzerPlugin {
    private def record(tree: Tree, operands: List[Tree], pt: Type): Unit = {
      val widened = operands.filter { case SyntheticWidening(_) => true; case _ => false }
      def expected(t: Tree) = pt.exists(_.typeSymbol == t.tpe.finalResultType.typeSymbol)
      if (widened.nonEmpty && widened.size < operands.size && !expected(widened.head)) tree.updateAttachment(Widened(widened))
    }
    override def pluginsTyped(tpe: Type, typer: analyzer.Typer, tree: Tree, mode: scala.reflect.internal.Mode, pt: Type): Type = {
      tree match {
        case If(_, a, b)       => record(tree, List(a, b), pt)
        case Match(_, cases)   => record(tree, cases.map(_.body), pt)
        case Try(b, catches, _) => record(tree, b :: catches.map(_.body), pt)
        case Apply(TypeApply(fun, targs), args) if fun.symbol != null && targs.forall(inferred) =>
          val formals = fun.symbol.paramss.headOption.getOrElse(Nil).map(p => dropByName(dropRepeated(p.tpe)).typeSymbol)
          val tparams = fun.symbol.typeParams
          val operands =
            args.zip(formals ++ List.fill(args.size - formals.size)(formals.lastOption.getOrElse(NoSymbol)))
          operands.groupBy(_._2).foreach { case (p, as) => if (tparams.contains(p)) record(tree, as.map(_._1), pt) }
        case _ =>
      }
      tpe
    }
    private def dropRepeated(t: Type) = if (isScalaRepeatedParamType(t)) t.typeArgs.head else t
  }
  private def inferred(t: Tree) = t match { case tt: TypeTree => tt.original == null; case _ => false }

  /** Finds what the typer discards, such as the names of annotation arguments. */
  private object SyntaxComponent extends PluginComponent {
    val global: Scala3LintPlugin.this.global.type = Scala3LintPlugin.this.global
    val runsAfter = List("parser")
    override val runsBefore = List("namer")
    val phaseName = "scala3-lint-syntax"
    def newPhase(prev: Phase): Phase = new StdPhase(prev) {
      def apply(unit: CompilationUnit): Unit = if (!unit.isJava) new Traverser {
        override def traverse(t: Tree): Unit = {
          t match {
            case Apply(_, NamedArg(Ident(TermName("using")), _) :: _) => report(t.asInstanceOf[Apply].args.head.pos.start)
            case Apply(f @ Select(q, n), args) if q.pos.isRange && args.exists { case Typed(_, Ident(tpnme.WILDCARD_STAR)) => true; case _ => false } && isInfix(q, f.pos.point, n) =>
              runReporting.warning(t.pos, Scala3MigrationMessages.INFIX_SPREAD(), WarningCategory.Scala3Migration, NoSymbol)
            case LabelDef(n, _, _) if n.startsWith(nme.DO_WHILE_PREFIX) =>
              runReporting.warning(t.pos, Scala3MigrationMessages.DO_WHILE(), WarningCategory.Scala3Migration, NoSymbol)
            case d: DefDef => d.vparamss.foreach(_.headOption.foreach(p => if (p.name == TermName("using")) report(p.pos.point)))
            case _ =>
          }
          super.traverse(t)
        }
        // XML literals and constructors are method calls too, but their names aren't in the source.
        private def isInfix(qual: Tree, at: Int, name: Name) = unit.source.content.startsWith(name.decode, at) &&
          unit.source.content.slice(qual.pos.end, at).forall(c => c.isWhitespace || c == ')')
        // A name that already has backquotes is fine.
        private def report(at: Int): Unit = if (unit.source.content.slice(at, at + 5).mkString == "using")
          runReporting.warning(
            Position.offset(unit.source, at),
            Scala3MigrationMessages.USING_ARGUMENT(),
            WarningCategory.Scala3Migration,
            NoSymbol,
            List(CodeAction("add backquotes", None, List(
              TextEdit(Position.offset(unit.source, at), "`"), TextEdit(Position.offset(unit.source, at + 5), "`")))))
      }.traverse(unit.body)
    }
  }

  private object Component extends PluginComponent {
    val global: Scala3LintPlugin.this.global.type = Scala3LintPlugin.this.global
    val runsAfter = List("typer")
    override val runsBefore = List("patmat")
    val phaseName = "scala3-lint"
    def newPhase(prev: Phase): Phase = new StdPhase(prev) {
      private lazy val out = resolvedFile.map(new PrintWriter(_))
      def apply(unit: CompilationUnit): Unit = if (!unit.isJava) {
        new Lint(unit).traverse(unit.body)
        out.foreach(new Resolved(unit, _).traverse(unit.body))
      }
      override def run(): Unit = { super.run(); out.foreach(_.close()); serialFile.foreach(_.close()) }
    }
  }

  private class Resolved(unit: CompilationUnit, out: PrintWriter) extends Traverser {
    override def traverse(t: Tree): Unit = {
      t match {
        case r: RefTree if r.symbol != null && r.symbol.isTerm && !r.symbol.hasPackageFlag && r.pos.isDefined =>
          out.println(s"${unit.source.file.path}:${r.pos.line} @${r.pos.point} ${r.symbol.fullName}${r.symbol.tpe.erasure}")
        case _ =>
      }
      super.traverse(t)
    }
  }

  private class Lint(unit: CompilationUnit) extends Traverser {
    // Looking one member up by a name from the source is safe, so only the calls that list members count.
    private val MembersOfClass = Set("getDeclaredFields", "getDeclaredMethods", "getFields", "getMethods")
    private val ScalacNames = List("$anonfun", "$lzycompute", "bitmap$", "$adapted")
    private lazy val StackFrame = rootMirror.getRequiredClass("java.lang.StackTraceElement")
    private lazy val MacroContext = rootMirror.getClassIfDefined("scala.reflect.macros.blackbox.Context")
    private lazy val reflectPackages =
      List("scala.reflect.runtime", "scala.reflect.api", "scala.reflect.internal", "scala.tools.reflect").map(rootMirror.getPackageIfDefined(_).moduleClass)
    private var enclosing: List[Symbol] = Nil
    private var reflectReported = Set.empty[Symbol]

    private def insert(at: Int, text: String) = TextEdit(Position.offset(unit.source, at), text)
    private def alarm(pos: Position, msg: String, title: String = "", edits: List[TextEdit] = Nil): Unit =
      runReporting.warning(
        pos,
        msg,
        WarningCategory.Scala3Migration,
        enclosing.headOption.getOrElse(NoSymbol),
        if (edits.isEmpty) Nil else List(CodeAction(title, None, edits)))

    private def widening(operand: Tree): Unit = operand match {
      case Block(_, e) => widening(e)
      case SyntheticWidening(q) =>
        val target = operand.tpe.finalResultType.typeSymbol.name
        val simple = q match { case _: RefTree | _: Apply | _: TypeApply | _: Literal => true; case _ => false }
        val infix = q match { case Apply(Select(l, n), _) => unit.source.content(l.pos.end) != '.'; case _ => false }
        val edits =
          if (!q.pos.isRange) Nil
          else if (simple && !infix) List(insert(q.pos.end, s".to$target"))
          else List(insert(q.pos.start, "("), insert(q.pos.end, s").to$target"))
        alarm(q.pos, NUMERIC_LUB(q.tpe.widen, target), "convert explicitly", edits)
      case _ =>
    }

    private def isMacroCode = enclosing.exists { s =>
      s.isMethod && s.paramss.flatten.exists(p => isContext(p.tpe)) ||
      s.isClass && s.info.members.exists(m => m.isTerm && !m.isMethod && isContext(m.tpe) || m.isGetter && isContext(m.tpe.finalResultType))
    }
    private def isContext(t: Type) = MacroContext != NoSymbol && t.baseClasses.contains(MacroContext)

    private def reflectUse(t: Tree, sym: Symbol): Unit =
      if (sym != null && sym != NoSymbol && !sym.hasPackageFlag && reflectPackages.exists(p => p != NoSymbol && sym.hasTransOwner(p))) {
        // once per member: one use tends to bring many references
        val member = enclosing.find(s => s.owner.isClass && !s.owner.isAnonymousClass).getOrElse(NoSymbol)
        if (!reflectReported(member) && !isMacroCode) {
          reflectReported += member
          alarm(t.pos, SCALA_REFLECT(sym.name.decode))
        }
      }

    private def written(t: Tree): Tree = t match {
      case tt: TypeTree if tt.original != null => written(tt.original)
      case _                                   => t
    }

    private def typeTree(t: Tree): Unit = t match {
      case tt: TypeTree if tt.original != null => typeTree(tt.original)
      case ExistentialTypeTree(tpt, where) =>
        if (where.exists(w => !w.name.startsWith("_$"))) alarm(t.pos, FOR_SOME())
        typeTree(tpt)
      case SelectFromTypeTree(qual, name) if qual.tpe != null && qual.tpe.dealias.typeSymbol.isAbstractType =>
        alarm(t.pos, ABSTRACT_PROJECTION(s"${qual.tpe}#$name", qual.tpe)); typeTree(qual)
      case AppliedTypeTree(tpt, args) =>
        if (tpt.tpe != null) tpt.tpe.typeSymbol.typeParams.zip(args).foreach {
          case (p, a) if p.typeParams.nonEmpty && written(a).symbol == AnyClass =>
            alarm(a.pos, ILL_KINDED_ANY(p.name))
          case _ =>
        }
        typeTree(tpt); args.foreach(typeTree)
      case _ =>
        reflectUse(t, t.symbol)
        t.children.foreach(typeTree)
    }

    /** Whether the pattern accepts every value of the type, which is when Scala 3 needs no `case`. */
    private def irrefutable(pat: Tree, tp: Type): Boolean = pat match {
      case Bind(_, p)    => irrefutable(p, tp)
      case Ident(_)      => pat.symbol == null || !pat.symbol.isStable || pat.symbol.owner.isTerm && treeInfo.isVarPattern(pat)
      case Typed(p, tpt) => tp <:< tpt.tpe && irrefutable(p, tp)
      case Apply(fun, args) =>
        val c = fun.tpe.finalResultType
        tp <:< c.typeSymbol.tpe_*.substituteTypes(c.typeSymbol.typeParams, c.typeSymbol.typeParams.map(_ => WildcardType)) && {
          val fields = c.typeSymbol.caseFieldAccessors.map(f => tp.memberType(f).finalResultType)
          fields.size == args.size && args.zip(fields).forall { case (a, f) => irrefutable(a, f) }
        }
      case UnApply(fun, args) =>
        val some = fun.tpe.finalResultType.baseType(SomeClass)
        some.typeArgs.headOption.exists { r =>
          val parts = if (args.size == 1) List(r) else r.baseType(TupleClass(args.size)).typeArgs
          parts.size == args.size && args.zip(parts).forall { case (a, p) => irrefutable(a, p) }
        }
      case _ => false
    }

    /** Library methods such as `Seq()` build a new collection from the argument, so only others can let it escape. */
    private def emptyVarargs(fun: Tree, args: List[Tree]): Boolean = {
      val s = fun.symbol
      s != null && s.isMethod && !s.isJavaDefined && !s.hasTransOwner(ScalaPackageClass) && (fun.tpe match {
        case MethodType(ps, _) => ps.nonEmpty && isScalaRepeatedParamType(ps.last.tpe) && args.size == ps.size - 1
        case _                 => false
      })
    }
    /**
     * The typer adds `()` where the source has none, so the source decides. How the method was declared is lost: one
     * without `()` that overrides a Java method gets the type of the Java method.
     */
    private def writtenEmptyArguments(t: Tree, qual: Tree, s: Symbol): Boolean =
      s != null && !s.isJavaDefined && s.allOverriddenSymbols.exists(_.isJavaDefined) && t.pos.isRange && unit.source.content(t.pos.end - 1) == ')' &&
        qual.tpe != null && qual.tpe.member(s.name).isOverloaded

    override def traverse(t: Tree): Unit = {
      t.attachments.get[Widened].foreach(_.operands.foreach(widening))
      val saved = enclosing
      t match { case d: DefTree if d.symbol != null => enclosing ::= d.symbol; case _ => }
      try t match {
        case Apply(Select(qual, _), Function(vd :: Nil, Match(_, CaseDef(pat, _, _) :: _)) :: Nil)
            if vd.name.startsWith(nme.CHECK_IF_REFUTABLE_STRING) =>
          if (!irrefutable(pat, vd.tpt.tpe)) {
            // The pattern of this synthetic filter has no range, so find its start in the source.
            val src = unit.source.content
            var start = pat.pos.point
            while (start > 0 && (Character.isJavaIdentifierPart(src(start - 1)) || src(start - 1) == '.')) start -= 1
            val before = new String(src, 0, start).reverse.dropWhile(c => c == ' ').reverse
            if (!before.endsWith(" case") && !before.endsWith("(case") && !before.endsWith("{case")) {
              val edits =
                if (before.lastOption.exists(c => c == '(' || c == '{' || c == ';' || c == '\n')) List(insert(start, "case ")) else Nil
              alarm(pat.pos, REFUTABLE_GENERATOR(), "add `case`", edits)
            }
          }
          traverse(qual)
        case Apply(fun @ Select(qual, _), Nil) if writtenEmptyArguments(t, qual, fun.symbol) =>
          alarm(t.pos, EMPTY_ARGUMENTS(fun.symbol.name), "remove `()`", List(TextEdit(Position.range(unit.source, t.pos.end - 2, t.pos.end - 2, t.pos.end), "")))
          super.traverse(t)
        case Apply(fun, args) if emptyVarargs(fun, args) =>
          alarm(t.pos, EMPTY_VARARGS(s"${fun.symbol.owner.name.decode}.${fun.symbol.name.decode}"))
          super.traverse(t)
        case cd: ClassDef =>
          val c = cd.symbol
          if (
            c.isNonBottomSubClass(SerializableClass) && !c.isTrait && !c.isAnonymousClass && !c.isAnonymousFunction &&
            !c.hasAnnotation(SerialVersionUIDAttr)
          ) {
            val kind = if (c.isNonBottomSubClass(ThrowableClass)) "Exception" else if (c.isCaseClass) "Case class" else "Class"
            val binaryName = c.javaBinaryNameString.replace('/', '.')
            alarm(cd.pos, SERIAL_VERSION_UID(kind, binaryName))
            if (cd.pos.isRange && !c.isLocalToBlock)
              serialFile.foreach(_.println(s"${cd.pos.start}\t$binaryName\t${unit.source.file.path}"))
          }
          if (c.isDerivedValueClass) cd.impl.parents.filter(_.tpe.typeSymbol == ComparableClass).foreach(p => alarm(p.pos, VALUE_CLASS_COMPARABLE(c.name)))
          super.traverse(t)
        case Template(parents, self, _) =>
          // the parser has already replaced `_` by a fresh name
          if (self.pos.isRange && unit.source.content(self.pos.start) == '_') {
            val start = self.pos.start
            alarm(self.pos, WILDCARD_SELF(), "name it `this`", List(TextEdit(Position.range(unit.source, start, start, start + 1), "this")))
          }
          super.traverse(t)
        // An annotation is the sign that a library looks for the field.
        case d: ValOrDefDef if d.symbol.isPrivate && d.symbol.owner.isTrait && d.symbol.isGetter && d.symbol.annotations.nonEmpty && d.symbol.tpe.finalResultType.dealias.typeArgs.nonEmpty =>
          alarm(d.pos, PRIVATE_TRAIT_FIELD(d.symbol.name)); super.traverse(t)
        case dd: DefDef if dd.symbol.isTermMacro =>
          alarm(dd.pos, MACRO_DEFINITION(dd.name.decode))
        case td: TypeDef => typeTree(td.rhs); super.traverse(t)
        case tt: TypeTree => if (tt.original != null) typeTree(tt.original) else ()
        case Literal(Constant(s: String)) =>
          ScalacNames.find(s.contains(_)).foreach(_ => alarm(t.pos, COMPILER_NAME(s.take(40))))
        case r: RefTree =>
          val s = r.symbol
          if (s != null && s.owner == ClassClass && MembersOfClass(s.name.toString)) alarm(r.pos, MEMBER_REFLECTION(s.name))
          if (s != null && s.owner == StackFrame && s.name.toString == "getMethodName") alarm(r.pos, STACK_METHOD_NAME())
          reflectUse(t, s)
          super.traverse(t)
        case _ => super.traverse(t)
      } finally enclosing = saved
    }
  }
}
