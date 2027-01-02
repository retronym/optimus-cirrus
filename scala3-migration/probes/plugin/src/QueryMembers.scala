package probe

import dotty.tools.dotc.*
import ast.untpd, untpd.*
import core.*, Contexts.*, Names.*, StdNames.*, Flags.*, Decorators.*, Constants.*
import util.SourceFile, util.Spans.Span

/** What companions hold for queries. The values of a @projected type are described by foo$md, so that a query can turn a path into a column.
 *  The body of a @reified method is kept as an expression in foo$reified, which takes the place of a call to it. */
abstract class QueryMembers:
  def annot(md: MemberDef, n: String)(using Context): Option[Tree]
  def path(n: String, sp: Span)(using Context): Tree

  private val arg = "arg$".toTermName
  private def projection(d: MemberDef)(using Context): Option[List[Tree]] =
    annot(d, "optimus.platform.projected").map { case Apply(_, args) => args; case _ => Nil }
  private def isKeyed(d: MemberDef)(using Context) = annot(d, "optimus.platform.key").isDefined || annot(d, "optimus.platform.indexed").isDefined
  private def flag(args: List[Tree], name: String, pos: Int, default: Boolean) =
    args.takeWhile(!_.isInstanceOf[NamedArg]).lift(pos).orElse(args.collectFirst { case NamedArg(n, v) if n.toString == name => v })
      .collect { case Literal(Constant(b: Boolean)) => b }.getOrElse(default)

  /** The path from `this` to a value inside an embeddable. */
  private def embeddedPath(d: DefDef)(using Context): Option[String] =
    def names(t: Tree): Option[List[String]] = t match
      case Ident(n) => Some(n.toString :: Nil)
      case Select(_: This | _: Super, n) => Some(n.toString :: Nil)
      case Select(q, n) => names(q).map(_ :+ n.toString)
      case _ => None
    names(d.rhs).filter(_.sizeIs > 1).map(_.mkString("."))

  /** Records on each @projected def where its value is stored. */
  def annotated(cd: TypeDef)(using Context): TypeDef =
    given SourceFile = ctx.source
    cd.rhs match
      case t: Template if t.body.exists { case d: DefDef => projection(d).isDefined; case _ => false } =>
        untpd.cpy.TypeDef(cd)(rhs = untpd.cpy.Template(t)(body = t.body.map {
          case d: DefDef if projection(d).isDefined =>
            val stored = embeddedPath(d).orElse(d.rhs match { case _: Tuple if isKeyed(d) => Some(""); case _ => None })
            stored.fold(d) { p =>
              val sp = d.nameSpan.focus
              val cls = path("optimus.platform.annotations.internal.AccelerateInfoAnnotation", sp)
              val a = Apply(Select(New(cls), nme.CONSTRUCTOR), NamedArg("path".toTermName, Literal(Constant(p))) :: Nil).withSpan(sp)
              untpd.cpy.DefDef(d)(d.name, d.paramss, d.tpt, d.rhs).withMods(d.mods.withAddedAnnotation(a)) }
          case s => s }))
      case _ => cd

  /** For the companion of an entity or event. */
  def members(cd: TypeDef, self: Tree)(using Context): List[Tree] = cd.rhs match
    case t: Template => t.body.collect { case d: DefDef if embeddedPath(d).isDefined => projection(d).map(described(d, self, _)) }.flatten ++ reified(cd, self)
    case _ => Nil

  /** For the companion of an embeddable. */
  def embeddableMembers(cd: TypeDef, self: Tree)(using Context): List[Tree] = cd.rhs match
    case t: Template =>
      given SourceFile = ctx.source
      val isProjected = annot(cd, "optimus.platform.embeddable").exists { case Apply(_, args) => flag(args, "projected", 0, false); case _ => false }
      val fields = if !isProjected || cd.mods.is(Trait) then Nil else params(t).map(p => described(p, self, projection(p).getOrElse(Nil)))
      val all = if fields.isEmpty then Nil else
        val list = Apply(Select(Select(Select(Ident(nme.ROOTPKG), nme.scala), "List".toTermName), nme.apply), fields.map(f => Ident(f.name)))
        ValDef("projectedMembers".toTermName, TypeTree(), list).withSpan(cd.nameSpan.focus).withMods(Modifiers(Final | Override | Lazy)) :: Nil
      fields ++ all ++ reified(cd, self)
    case _ => Nil

  private def params(t: Template)(using Context): List[ValDef] = t.constr.paramss.flatten.collect { case v: ValDef => v }
  private def support(n: String)(using SourceFile) = n.split('.').foldLeft(Ident(nme.ROOTPKG): Tree)((q, s) => Select(q, s.toTermName))
  private def lambda(ps: List[ValDef], body: Tree)(using SourceFile) = Function(ps.map(_.withFlags(Param)), body)

  private def described(d: ValOrDefDef, self: Tree, args: List[Tree])(using Context): ValDef =
    given SourceFile = ctx.source
    val sp = d.nameSpan.focus
    val as = Literal(Constant(d.name.toString)) :: Literal(Constant(flag(args, "indexed", 0, false))) :: Literal(Constant(flag(args, "queryable", 1, true))) ::
      lambda(ValDef(arg, self, EmptyTree) :: Nil, Select(Ident(arg), d.name)) :: Nil
    ValDef(s"${d.name}$$md".toTermName, TypeTree(), Apply(support("optimus.graph.PluginSupport.genProjectedMember"), as)).withSpan(sp).withMods(Modifiers(Final | Lazy))

  private def reified(cd: TypeDef, self: Tree)(using Context): List[Tree] =
    given SourceFile = ctx.source
    val t = cd.rhs.asInstanceOf[Template]
    val own = params(t).map(_.name).toSet[Name]
    t.body.collect { case d: DefDef if annot(d, "optimus.platform.reified").isDefined && !d.rhs.isEmpty =>
      val sp = d.nameSpan.focus
      val ps = d.paramss.flatten.collect { case p: ValDef => ValDef(p.name, p.tpt, EmptyTree) }
      val body = OnArg(own, ps.map(_.name).toSet).transform(d.rhs)
      ValDef(s"${d.name}$$reified".toTermName, TypeTree(), Apply(support("optimus.graph.PluginSupport.genReifiedLambda"), lambda(ValDef(arg, self, EmptyTree) :: ps, body) :: Nil))
        .withSpan(sp).withMods(Modifiers(Final | Lazy))
    }

  /** The method's body with the instance as a parameter. The macro reports what it can't turn into an expression. */
  private class OnArg(own: Set[Name], hidden: Set[Name]) extends UntypedTreeMap:
    override def transform(t: Tree)(using Context): Tree =
      given SourceFile = ctx.source
      t match
        case Ident(n) if n.isTermName && own(n) && !hidden(n) => Select(Ident(arg).withSpan(t.span), n).withSpan(t.span)
        case _: This | _: Super => Ident(arg).withSpan(t.span)
        case Function(ps, body) =>
          val inner = OnArg(own, hidden ++ ps.collect { case p: ValDef => p.name; case Ident(n) => n })
          untpd.cpy.Function(t)(ps, inner.transform(body))
        case _ => super.transform(t)
