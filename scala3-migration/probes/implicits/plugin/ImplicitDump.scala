package optimus.implicitdump

import java.io.PrintWriter
import scala.tools.nsc.{Global, Phase}
import scala.tools.nsc.plugins.{Plugin, PluginComponent}

/**
 * Writes what 2.13 resolved, right after typer, in the same format as TastyImplicits does for Scala 3: file, line, start, end, kind, name, value, detail.
 *   arg, conv   implicit arguments and conversions: called method, implicits, implicits with type arguments
 *   call        a member that the source refers to: name, the class that first declares it, that class with the erased parameter types
 *   num         a numeric widening: the two types
 *   lit         a literal: its type, after any conversion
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

  // The declaration that a member overrides first, so that a receiver of another static type gives the same result.
  private val roots = perRunCaches.newMap[Symbol, (String, String)]()
  private def erasedName(t: Type): String = t match {
    case TypeRef(_, definitions.ByNameParamClass, _)               => "scala.Function0"
    case TypeRef(_, definitions.RepeatedParamClass, _)             => "scala.collection.immutable.Seq"
    case TypeRef(_, definitions.JavaRepeatedParamClass, List(a))   => erasedName(a) + "[]"
    case _ => erasure.scalaErasure(t) match {
      case TypeRef(_, definitions.ArrayClass, List(a)) => erasedName(a) + "[]"
      case e                                           => full(e.typeSymbol)
    }
  }
  // Scala 3 refers to the field of a constructor parameter in the arguments of the parent class too
  private def isClassParam(s: Symbol) = s.isParameter && s.owner.isPrimaryConstructor
  private def member(s: Symbol): (String, String) = if (isClassParam(s)) { val id = full(s.owner.owner) + "." + memberName(s); (id, id) } else roots.getOrElseUpdate(s, {
    val r = if (s.isConstructor) s else s.allOverriddenSymbols.filterNot(o => s.owner.isModuleClass && o.owner.fullName.startsWith("scala.Function")).lastOption.getOrElse(s)
    val id = full(r.owner) + "." + memberName(r)
    def params(s: Symbol) = if (s.isMethod && !s.isAccessor) s.info.paramss.flatten.map(p => erasedName(p.info)).mkString("(", ", ", ")") else ""
    (id, id + params(r) + "\t" + (s :: s.allOverriddenSymbols).map(o => full(o.owner)).mkString(" ") + params(s))
  })
  private def memberName(s: Symbol) = if (s.isConstructor) "new " + s.owner.name.decoded else s.name.decoded.trim.stripSuffix("_=")
  private def isMember(s: Symbol) = s != null && s != NoSymbol && s.isTerm && !s.isOverloaded && !s.isModule && !s.hasPackageFlag && (s.owner.isClass || isClassParam(s)) && !s.name.containsName("$default$")
  private val conversions = Set("toByte", "toShort", "toChar", "toInt", "toLong", "toFloat", "toDouble")
  private object Widened {
    def unapply(t: Tree): Option[(Tree, String)] = t match {
      case Select(q, n) if conversions(n.toString) && q.tpe != null && definitions.isNumericValueType(q.tpe.widen) && t.pos.isDefined && q.pos.isDefined && t.pos.end == q.pos.end =>
        Some((q, full(q.tpe.widen.dealias.typeSymbol) + " -> " + full(t.tpe.finalResultType.typeSymbol)))
      case _ => None
    }
  }

  private def posOf(t: Tree): Position = t match { case Expanded(e) => posOf(e); case _ => t.pos }

  private class Dump(out: PrintWriter) extends Traverser {
    // A tree without a range is a copy that the compiler made: a default argument is also in the getters of apply and copy.
    private def event(pos: Position, start: Int, end: Int, kind: String, name: String, value: Boolean => String): Unit =
      if (pos.isRange || name.startsWith("new ") && pos.isDefined) out.println(List(pos.source.file.path, pos.source.offsetToLine(end) + 1, start, end, kind, name, value(false), value(true)).mkString("\t"))
    private var calls = true
    private var assigning = false // in x += 1 or x(i) += 1, whose reads and operator have no range
    private def assign(on: Boolean)(op: => Unit): Unit = { val saved = assigning; assigning = on; op; assigning = saved }
    private val seen = collection.mutable.HashSet[String]()
    private def write(pos: Position, start: Int, end: Int, kind: String, name: String, value: String, detail: String): Unit = {
      // The body of a partial function is there twice
      val l = List(pos.source.file.path, pos.source.offsetToLine(end) + 1, start, end, kind, name, value, detail).mkString("\t")
      if (seen.add(l)) out.println(l)
    }
    private def call(s: Symbol, pos: Position, end: Int): Unit = if (calls && isMember(s)) { val (id, sig) = member(s); write(pos, 0, end, "call", memberName(s), id, sig) }
    // for { x <- xs; y = e } is xs.map { x => val y = e; (x, y) } first
    private object Binding {
      def unapply(t: Tree): Option[Tree] = t match {
        case Apply(f, List(Function(List(_), b))) if t.symbol != null && t.symbol.name.string_==("map") && binds(b) && f.pos.isDefined => Some(treeInfo.dissectApplied(f).core).collect { case Select(q, _) if q.pos.isRange => q }
        case Apply(f: Apply, _) => unapply(f)
        case _ => None
      }
    }
    private def binds(t: Tree): Boolean = t match {
      case Block(_ :+ (_: ValDef), Apply(tuple, _ :: _ :: _)) => definitions.isTupleSymbol(tuple.symbol.owner.companionClass)
      case Match(_, List(c)) => binds(c.body)
      case _ => false
    }
    private val bindings = collection.mutable.HashSet[Position]()
    override def traverse(t: Tree): Unit = t match {
      case Binding(q) if bindings.add(q.pos) => write(q.pos, 0, q.pos.end, "bind", "", "", ""); traverse(t)
      case Expanded(e) => traverse(e)
      case Widened(q, types) =>
        if (q.pos.isRange) write(q.pos, q.pos.start, q.pos.end, "num", "", types, types)
        traverse(q)
      case UnApply(f, as) =>
        if (t.pos.isRange) call(treeInfo.dissectApplied(f).callee.symbol, t.pos, t.pos.end)
        val saved = calls; calls = false; traverse(f); calls = saved
        as.foreach(traverse)
      case Apply(tt: TypeTree, as) => // a pattern of a case class, for which Scala 3 calls unapply
        if (t.pos.isRange && calls) { val c = full(t.tpe.typeSymbol); write(t.pos, 0, t.pos.end, "call", "unapply", c + ".unapply", c + ".unapply(" + erasedName(t.tpe) + ")") }
        as.foreach(traverse)
      case Apply(f @ Select(q, n), as) if n.endsWith("_$eq") || n.string_==("update") =>
        traverse(f); assign(true)(as.foreach(traverse))
      case Assign(l, r) => traverse(l); assign(true)(traverse(r))
      case d: DefDef if d.symbol != null && d.symbol.isSynthetic => // hashCode and the like of a case class
        val saved = calls; calls = false; super.traverse(t); calls = saved
      case _: Function | _: DefTree => assign(false)(super.traverse(t))
      case Literal(c) =>
        if (t.pos.isRange && c.tag != UnitTag && c.tag != ClazzTag) { val n = full(c.tpe.widen.typeSymbol); write(t.pos, t.pos.start, t.pos.end, "lit", "", n, n) }
      case Select(_: Super, _) if t.symbol != null && t.symbol.isConstructor =>
        if (t.pos.isDefined) call(t.symbol, t.pos, t.pos.end)
      case r: RefTree if !r.isType =>
        // applyOrElse passes on to its default
        if (r.pos.isRange && !(r.pos.isTransparent && r.symbol.name.decoded == "apply")) call(r.symbol, r.pos, r.pos.end)
        else if (assigning && r.pos.isDefined && !r.pos.isRange) call(r.symbol, r.pos, r.pos.point)
        super.traverse(t)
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
