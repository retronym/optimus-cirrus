package optimus.implicitdump

import java.io.PrintWriter
import scala.tools.nsc.{Global, Phase}
import scala.tools.nsc.plugins.{Plugin, PluginComponent}

/**
 * Writes every implicit that 2.13 inserted, right after typer, in the same format as TastyImplicits does for Scala 3:
 * file, line, start, end, arg|conv, called method, implicits, implicits with type arguments.
 */
class ImplicitDump(val global: Global) extends Plugin {
  import global._
  val name = "implicitdump"
  val description = "writes the implicits that typer inserted"
  private var file = ""
  override def init(options: List[String], error: String => Unit): Boolean = { file = options.head; true }
  val components: List[PluginComponent] = List(Component)

  private object Component extends PluginComponent {
    val global: ImplicitDump.this.global.type = ImplicitDump.this.global
    val phaseName = "implicitdump"
    val runsAfter = List("typer")
    override val runsRightAfter = Some("typer")
    def newPhase(prev: Phase): Phase = new StdPhase(prev) {
      private lazy val out = new PrintWriter(file)
      def apply(unit: CompilationUnit): Unit = if (!unit.isJava) new Dump(out).traverse(unit.body)
      override def run(): Unit = { super.run(); out.close() }
    }
  }

  private object Expanded {
    def unapply(t: Tree): Option[Tree] = t.attachments.get[analyzer.MacroExpansionAttachment].map(_.expandee).filter(_ ne t)
  }

  private def full(s: Symbol): String = s.fullNameAsName('.').decoded
  private def symName(s: Symbol): String = {
    val n = s.name.decoded.trim
    if (s.owner.isClass && !s.isParameter) full(s.owner) + "." + n else n
  }
  private def tpe(t: Type): String = t.dealiasWiden match {
    case NoType | null                    => "?"
    case RefinedType(ps, _)               => ps.map(tpe).mkString(" & ")
    case ExistentialType(_, u)            => tpe(u)
    case PolyType(ps, r)                  => ps.map(_.name.decoded).mkString("[", ", ", "] => ") + tpe(r)
    case BoundedWildcardType(_) | WildcardType => "_"
    case AnnotatedType(_, u)              => tpe(u)
    case TypeRef(_, s, as) if s.isExistential => "_"
    case TypeRef(_, s, as)                =>
      (if (s.isClass || s.owner.isClass && !s.isParameter) full(s) else s.name.decoded) + (if (as.isEmpty) "" else as.map(tpe).mkString("[", ", ", "]"))
    case o                                => full(o.typeSymbol)
  }
  private val tagLike = Set("scala.reflect.ClassTag", "scala.reflect.ClassManifestFactory", "scala.reflect.ManifestFactory", "scala.reflect.Manifest")
  private def render(t: Tree, types: Boolean): String = t match {
    case Expanded(e) => render(e, types)
    // The macros that make a tag: a class tag and a manifest are the same thing to Scala 3.
    case _: GenericApply | _: RefTree if t.symbol != null && t.symbol.name.decoded == "materializeClassTag" =>
      "tag" + (if (types) treeInfo.dissectApplied(t).targs.map(a => tpe(a.tpe)).mkString("[", "", "]") else "")
    case _: GenericApply | _: RefTree if t.symbol != null && Set("materializeTypeTag", "materializeWeakTypeTag")(t.symbol.name.decoded) =>
      "typetag" + (if (types) treeInfo.dissectApplied(t).targs.map(a => tpe(a.tpe)).mkString("[", "", "]") else "")
    case _: GenericApply | _: RefTree if t.symbol != null && t.symbol != NoSymbol && tagLike(t.symbol.owner.fullName) =>
      "tag" + (if (types) t.tpe.dealiasWiden.typeArgs.headOption.orElse(t.tpe.baseTypeSeq.toList.find(_.typeSymbol.fullName == "scala.reflect.ClassTag").flatMap(_.typeArgs.headOption)).map(tpe).mkString("[", "", "]") else "")
    case Apply(f, as)     => render(f, types) + as.map(render(_, types)).mkString("(", ", ", ")")
    case TypeApply(f, as) => render(f, types) + (if (types) as.map(a => tpe(a.tpe)).mkString("[", ", ", "]") else "")
    case Select(q, _)     => prefix(q, types) + symName(t.symbol)
    case Ident(_)         => symName(t.symbol)
    case This(_)          => "this"
    case Typed(e, _)      => render(e, types)
    case Function(_, b)   => "fn " + render(b, types)
    case Block(Nil, e)    => render(e, types)
    case Block(List(ValDef(_, _, _, _)), e) => render(e, types)
    case Block(List(d: DefDef), _) => "fn " + render(d.rhs, types)
    case Literal(_)       => "literal"
    case o                => o.getClass.getSimpleName
  }
  // The instance that a member was selected from, when it isn't an object, a package or this.
  private def prefix(q: Tree, types: Boolean): String = q match {
    case _: This | _: Super                                                 => ""
    case _ if q.symbol != null && (q.symbol.isModule || q.symbol.hasPackageFlag) => ""
    case _                                                                  => "{" + render(q, types) + "}"
  }
  private def callee(t: Tree): String = t match {
    case Expanded(e)                  => callee(e)
    case Apply(f, _)                  => callee(f)
    case TypeApply(f, _)              => callee(f)
    case r: RefTree if r.symbol != null && r.symbol.isConstructor => "new " + r.symbol.owner.name.decoded
    case r: RefTree                   => r.name.decoded
    case o                            => o.getClass.getSimpleName
  }

  private def posOf(t: Tree): Position = t match { case Expanded(e) => posOf(e); case _ => t.pos }

  private class Dump(out: PrintWriter) extends Traverser {
    // A tree without a range is a copy that the compiler made: a default argument is also in the getters of apply and copy.
    private def event(pos: Position, start: Int, end: Int, kind: String, name: String, value: Boolean => String): Unit =
      if (pos.isRange || name.startsWith("new ") && pos.isDefined) out.println(List(pos.source.file.path, pos.source.offsetToLine(end) + 1, start, end, kind, name, value(false), value(true)).mkString("\t"))
    override def traverse(t: Tree): Unit = t match {
      case Expanded(e) => traverse(e)
      case a: ApplyToImplicitArgs =>
        val p = posOf(a.fun)
        event(p, 0, if (p.isRange) p.end else if (p.isDefined) p.point else 0, "arg", callee(a.fun), ty => a.args.map(render(_, ty)).mkString("; "))
        traverse(a.fun)
      case a: ApplyImplicitView =>
        val p = posOf(a.args.head)
        event(p, if (p.isRange) p.start else 0, if (p.isRange) p.end else if (p.isDefined) p.point else 0, "conv", "", render(a.fun, _))
        traverse(a.args.head)
      case tt: TypeTree => ()
      case _            => super.traverse(t)
    }
  }
}
