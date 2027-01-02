package probe

import dotty.tools.dotc.*
import ast.{tpd, untpd}
import core.*, Contexts.*, Names.*, StdNames.*, Symbols.*, Types.*, Flags.*, Decorators.*, Constants.*
import util.SourceFile, util.Spans.Span

/** Entities inside a class. Every instance of the class has its own companion object for them, but tweaks and the agent need one property
 *  info for each property. So the infos are in the companion of the outermost class, and the entity's own companion refers to them. */
class NestedInfos:
  import untpd.*
  private case class Enclosing(name: String, isClass: Boolean, inPackageObject: Boolean, tparams: Set[Name] = Set.empty)
  private var pkg: List[String] = Nil
  private var enclosing: List[Enclosing] = Nil
  private var local = false
  private val shared = collection.mutable.LinkedHashMap[String, List[Tree]]()

  /** Keeps track of what encloses the tree that `op` transforms. */
  def enter[T](tree: Tree)(op: => T)(using Context): T =
    val saved = (pkg, enclosing, local)
    tree match
      case p: PackageDef => pkg = pkg ++ names(p.pid).filter(_ != nme.EMPTY_PACKAGE.toString)
      case TypeDef(n, t: Template) => enclosing = enclosing :+ Enclosing(n.toString, true, false, t.constr.paramss.flatten.collect { case p: TypeDef => p.name }.toSet); local = false
      case m: ModuleDef => enclosing = enclosing :+ Enclosing(m.name.toString, false, m.mods.is(Package)); local = false
      case _: ValOrDefDef | _: Block | _: Function => local = enclosing.nonEmpty
      case _ =>
    try op finally { pkg = saved._1; enclosing = saved._2; local = saved._3 }
  private def names(t: Tree): List[String] = t match { case Ident(n) => n.toString :: Nil; case Select(q, n) => names(q) :+ n.toString; case _ => Nil }

  def isLocal = local
  /** Whether a name is a type parameter of an enclosing class. */
  def isTypeParam(n: Name) = enclosing.exists(_.tparams(n))
  def isNested = enclosing.exists(_.isClass)
  def atTopLevel = enclosing.isEmpty && !local
  private def prefix(entity: Name) = (enclosing.tail.map(_.name) :+ entity.toString).mkString("", "_", "_")
  private def add(name: String, tpt: Tree, rhs: Tree, sp: Span)(using Context): Tree =
    given SourceFile = ctx.source
    val top = enclosing.head
    shared(top.name) = shared.getOrElse(top.name, Nil) :+ ValDef(name.toTermName, tpt, rhs).withSpan(sp).withMods(Modifiers())
    val path = pkg ++ (top.name :: (if top.inPackageObject then "package" :: Nil else Nil))
    // Nothing can refer to the empty package by name.
    val root = if pkg.isEmpty && !top.inPackageObject then Ident(path.head.toTermName) else Select(Ident(nme.ROOTPKG), path.head.toTermName)
    Select(path.tail.foldLeft(root: Tree)((q, s) => Select(q, s.toTermName)), name.toTermName).withSpan(sp)

  /** Moves the infos of an entity to the outermost companion, and returns what takes their place. The types of the originals can only be
   *  written inside the class. The moved ones have wide types, and PropertyInfoTypes.of gives the others the type of the original. */
  def share(entity: MemberDef, infos: List[Tree], isObject: Boolean)(using Context): List[Tree] =
    given SourceFile = ctx.source
    val sp = entity.nameSpan.focus
    def term(n: String): Tree = n.split('.').foldLeft(Ident(nme.ROOTPKG): Tree)((q, s) => Select(q, s.toTermName))
    def tpe(n: String): Tree = n.split('.') match { case ns => Select(term(ns.init.mkString(".")), ns.last.toTypeName) }
    add(prefix(entity.name) + (if isObject then "$info" else "info"), tpe(s"optimus.entity.${if isObject then "" else "Class"}EntityInfo"), Literal(Constant(null)), sp)
    infos.map {
      case v: ValDef =>
        val n = v.name
        def forwarder(tpt: Tree, rhs: Tree) = DefDef(n, Nil, tpt, rhs).withSpan(v.span).withMods(v.mods)
        v.rhs match
          case rhs @ Apply(sig @ Select(_, kind), name :: flags :: _ :: Nil) if kind.toString.last.isDigit =>
            val arity = kind.toString.dropWhile(!_.isDigit).toInt
            val wide = Apply(TypeApply(sig, tpe("optimus.platform.storable.Entity") :: List.fill(arity + 1)(tpe("scala.Any"))), name :: flags :: Literal(Constant(null)) :: Nil)
            forwarder(TypeTree(), Apply(Apply(term("optimus.graph.PropertyInfoTypes.of"), add(prefix(entity.name) + n, TypeTree(), wide, v.span) :: Nil), rhs :: Nil))
          case _ => forwarder(tpe("optimus.graph.GenPropertyInfo"), add(prefix(entity.name) + n, TypeTree(), v.unforcedRhs.asInstanceOf[Tree], v.span))
      case t => report.error("the plugin does not support keys and indexes in an entity inside a class", entity.srcPos); t
    }

  /** Adds the shared infos to the outermost companions. They come first, so that code in the companion can call nodes. */
  def addShared(stats: List[Tree])(using Context): List[Tree] =
    given SourceFile = ctx.source
    val modules = stats.collect { case m: ModuleDef => m.name.toString }.toSet
    val out = stats.flatMap {
      case m: ModuleDef if shared.contains(m.name.toString) =>
        untpd.cpy.ModuleDef(m)(m.name, untpd.cpy.Template(m.impl)(body = shared(m.name.toString) ++ m.impl.body)).withMods(m.mods) :: Nil
      case cd @ TypeDef(n, _: Template) if shared.contains(n.toString) && !modules(n.toString) =>
        ModuleDef(n.toTermName, Template(untpd.emptyConstructor, Nil, Nil, EmptyValDef, shared(n.toString))).withSpan(cd.nameSpan.focus)
          .withMods(Modifiers(cd.mods.flags & AccessFlags, cd.mods.privateWithin, Nil)) :: cd :: Nil
      case t => t :: Nil
    }
    shared.clear()
    out

/** Where the infos of an entity are, after typer. */
object NestedInfos:
  def isNested(cls: Symbol)(using Context): Boolean = !cls.isStatic
  def holder(cls: Symbol)(using Context): Symbol =
    val top = cls.topLevelClass
    if top.is(ModuleClass) then top else top.companionModule.moduleClass
  def prefix(cls: Symbol)(using Context): String =
    def name(s: Symbol) = (if s.is(ModuleClass) then s.sourceModule else s).name.toString
    def names(s: Symbol): List[String] = if s == s.topLevelClass then Nil else names(s.owner.enclosingClass) :+ name(s)
    names(cls).mkString("", "_", "_")
