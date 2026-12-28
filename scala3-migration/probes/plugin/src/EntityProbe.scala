package probe

import dotty.tools.dotc.*
import ast.{tpd, untpd}
import ast.Trees.*
import core.*, Contexts.*, Names.*, StdNames.*, Symbols.*, Types.*, Flags.*, Decorators.*, Constants.*
import Annotations.*, DenotTransformers.*, Denotations.*, NameKinds.*, NameOps.*
import plugins.*
import util.SourceFile

/** Optimus-style entity transforms on stock dotc.
 *  -P:entityprobe:loom emits null bodies for the synthesized methods, as the 2.13 plugin does in loom mode. */
class EntityProbe extends StandardPlugin:
  val name = "entityprobe"
  val description = "spike: Optimus-style entity transforms on stock dotc"
  override def initialize(options: List[String])(using Context): List[PluginPhase] =
    // The interactive compiler has only parser and typer, and scheduling against an absent phase throws.
    if ctx.mode.is(Mode.Interactive) then new AdjustAst :: Nil
    else new AdjustAst :: new GenNodeMethods(options.contains("loom")) :: new LoomAnnotation :: Nil

/** What optimus_adjustast and optimus_propertyinfo do: everything user code can name has to exist before typer. */
class AdjustAst extends PluginPhase:
  import untpd.*
  val phaseName = "optimus_adjustast"
  override val runsAfter = Set("parser")
  override val runsBefore = Set("typer")
  // -Ycheck would type-check the still empty tree at a phase before typer, which leaves JDK classes half loaded.
  override def isCheckable = false
  override def run(using Context): Unit =
    val unit = ctx.compilationUnit
    if !unit.isJava then unit.untpdTree = Adjust.transform(unit.untpdTree)

  private def hasAnnot(md: MemberDef, n: String)(using Context) = md.mods.annotations.exists {
    case Apply(Select(New(Ident(name)), _), _) => name.toString == n
    case _ => false
  }

  private object Adjust extends UntypedTreeMap:
    override def transformStats(trees: List[Tree], owner: Symbol)(using Context): List[Tree] =
      val out = super.transformStats(trees, owner)
      val entities = out.collect { case cd: TypeDef if cd.rhs.isInstanceOf[Template] && hasAnnot(cd, "entityA") => cd.name.toString -> cd }.toMap
      if entities.isEmpty then out
      else
        val modules = out.collect { case m: ModuleDef => m.name.toString }.toSet
        out.flatMap {
          case cd @ TypeDef(cname, t: Template) if entities.contains(cname.toString) =>
            given SourceFile = ctx.source
            val sp = cd.nameSpan.focus
            val cd1 = cpy.TypeDef(cd)(rhs = cpy.Template(t)(parents = t.parents :+ optType("Entity", sp))).withMods(cd.mods)
            if modules(cname.toString) then cd1 :: Nil
            else ModuleDef(cname.toTermName,
              Template(emptyConstructor, companionBase(cd, sp) :: Nil, Nil, EmptyValDef, companionMembers(cd, Set.empty))).withSpan(sp) :: cd1 :: Nil
          case md @ ModuleDef(mname, impl) if entities.contains(mname.toString) =>
            given SourceFile = ctx.source
            val cd = entities(mname.toString)
            val defined = impl.body.collect { case d: MemberDef => d.name.toString }.toSet
            untpd.cpy.ModuleDef(md)(mname, cpy.Template(impl)(
              parents = impl.parents :+ companionBase(cd, md.nameSpan.focus),
              body = impl.body ++ companionMembers(cd, defined))).withMods(md.mods) :: Nil
          case other => other :: Nil
        }

  private def opt(sp: util.Spans.Span)(using Context) = Select(Ident(nme.ROOTPKG), "opt".toTermName).withSpan(sp)
  private def optType(n: String, sp: util.Spans.Span)(using Context) = Select(opt(sp), n.toTypeName).withSpan(sp)
  private def tparams(t: Template)(using Context) = t.constr.paramss.collect { case ps @ ((_: TypeDef) :: _) => ps.asInstanceOf[List[TypeDef]] }.flatten
  private def companionBase(cd: TypeDef, sp: util.Spans.Span)(using Context) =
    val tps = tparams(cd.rhs.asInstanceOf[Template])
    val self = if tps.isEmpty then Ident(cd.name).withSpan(sp)
               else AppliedTypeTree(Ident(cd.name).withSpan(sp), tps.map(_ => TypeBoundsTree(EmptyTree, EmptyTree).withSpan(sp))).withSpan(sp)
    AppliedTypeTree(optType("EntityCompanion", sp), self).withSpan(sp)

  private def companionMembers(cd: TypeDef, defined: Set[String])(using Context): List[Tree] =
    given SourceFile = ctx.source
    val t = cd.rhs.asInstanceOf[Template]
    val nodes = t.body.collect { case d: ValOrDefDef if hasAnnot(d, "nodeA") && !d.mods.isAllOf(PrivateLocal) => d }
    val once = nodes.groupBy(_.name).collect { case (n, _ :: Nil) => n }.toSet
    val infos = nodes.filter(d => once(d.name) && !defined(d.name.toString)).map(info(cd, _))
    // A forwarder for the constructor, with its default arguments, as @entity classes have today.
    val applyDef =
      if defined("apply") || cd.mods.is(Case) || cd.mods.is(Abstract) || cd.mods.is(Trait) || t.constr.mods.is(Private) then Nil
      else
        val sp = cd.nameSpan.focus
        val paramss = t.constr.paramss.map(_.map {
          case v: ValDef  => cpy.ValDef(v)().withMods(Modifiers(v.mods.flags & (GivenOrImplicit | Erased) | Param))
          case p: TypeDef => cpy.TypeDef(p)().withMods(Modifiers(Param))
        }).asInstanceOf[List[ParamClause]]
        val tps = tparams(t)
        val tp = if tps.isEmpty then Ident(cd.name) else AppliedTypeTree(Ident(cd.name), tps.map(p => Ident(p.name)))
        val vargs = paramss.collect { case vs @ ((_: ValDef) :: _) => vs.asInstanceOf[List[ValDef]]; case Nil => Nil }
        val rhs = vargs.foldLeft(Select(New(tp), nme.CONSTRUCTOR): Tree)((f, vs) =>
          val a = Apply(f, vs.map(v => v.tpt match
            case PostfixOp(_, op) if op.name == tpnme.raw.STAR => Typed(Ident(v.name), Ident(tpnme.WILDCARD_STAR))
            case _ => Ident(v.name)))
          if vs.exists(_.mods.is(Given)) then a.setApplyKind(ApplyKind.Using) else a)
        DefDef(nme.apply, paramss, TypeTree(), rhs).withSpan(sp).withMods(Modifiers(Synthetic)) :: Nil
    infos ++ applyDef

  /** val foo = PropertyInfoN.mk((e: E) => e.foo). Eta expansion supplies the parameter types, so types that are only in
   *  scope inside the class work, and inferred results need no special support. Type parameters are pinned to their bounds. */
  private def info(cd: TypeDef, d: ValOrDefDef)(using Context): Tree =
    given SourceFile = ctx.source
    val sp = d.nameSpan.focus
    val clsTps = tparams(cd.rhs.asInstanceOf[Template])
    val (defTps, vss) = d match
      case dd: DefDef => (dd.paramss.collect { case ps @ ((_: TypeDef) :: _) => ps.asInstanceOf[List[TypeDef]] }.flatten,
                          dd.paramss.collect { case vs @ ((_: ValDef) :: _) => vs.asInstanceOf[List[ValDef]]; case Nil => Nil })
      case _ => (Nil, Nil)
    // Substituted syntactically: with block-local aliases the alias symbols leak into the inferred type of the val.
    def bound(p: TypeDef): Tree = p.rhs match
      case TypeBoundsTree(_, h, _) if !h.isEmpty => h
      case ContextBounds(TypeBoundsTree(_, h, _), _) if !h.isEmpty => h
      case _ => Select(Select(Ident(nme.ROOTPKG), nme.scala), tpnme.Any)
    val pins = (clsTps ++ defTps).map(p => p.name -> bound(p)).toMap
    val pin = new UntypedTreeMap:
      override def transform(t: Tree)(using Context) = t match
        case Ident(n: TypeName) if pins.contains(n) => pins(n)
        case _ => super.transform(t)
    val self = if clsTps.isEmpty then Ident(cd.name) else AppliedTypeTree(Ident(cd.name), clsTps.map(bound))
    val e = "e$".toTermName
    val sel0 = Select(Ident(e), d.name)
    val sel = if defTps.isEmpty then sel0 else TypeApply(sel0, defTps.map(bound))
    val arity = vss.map(_.size)
    val explicit = vss.flatten.exists(v => v.mods.isOneOf(GivenOrImplicit) || v.tpt.isInstanceOf[ByNameTypeTree]) || vss.size > 1 || arity == List(0)
    val body =
      if !explicit then sel
      else vss.foldLeft(sel: Tree)((f, vs) =>
        val a = Apply(f, vs.map(v => Ident(v.name)))
        if vs.exists(_.mods.is(Given)) then a.setApplyKind(ApplyKind.Using) else a)
    def strip(t: Tree) = t match { case ByNameTypeTree(r) => r; case t => t }
    val inner = if explicit && vss.flatten.nonEmpty then
      Function(vss.flatten.map(v => ValDef(v.name, pin.transform(strip(v.tpt)), EmptyTree).withFlags(Param)), body) else body
    val fn = Function(ValDef(e, self, EmptyTree).withFlags(Param) :: Nil, inner)
    val mk = Apply(Select(Select(opt(sp), s"PropertyInfo${arity.sum}".toTermName), "mk".toTermName), Literal(Constant(d.name.toString)) :: fn :: Nil)
    ValDef(d.name.toTermName, TypeTree(), mk).withSpan(sp).withMods(Modifiers(d.mods.flags & AccessFlags, d.mods.privateWithin, Nil))

object Nodes:
  val Suffixes = List("$queued", "$newNode")
  def nodeAnnot(using Context) = getClassIfDefined("opt.nodeA")
  def nodeCls(using Context) = requiredClass("opt.Node")
  def isDirect(s: Symbol)(using Context): Boolean =
    s.isTerm && s.maybeOwner.isClass && !s.is(JavaDefined) && nodeAnnot.exists && s.hasAnnotation(nodeAnnot)
  /** super$foo, which PostTyper adds for super.foo in traits, where foo is a node. */
  def accessedNode(acc: Symbol)(using Context): (Name, Name) = acc.name.unexpandedName match
    case SuperAccessorName(ExpandPrefixName(n, mix)) => (n, mix)
    case SuperAccessorName(n) => (n, nme.EMPTY)
    case _ => (nme.EMPTY, nme.EMPTY)
  def isAccessor(s: Symbol)(using Context): Boolean =
    s.isTerm && s.is(Method) && s.maybeOwner.isClass && s.name.unexpandedName.is(SuperAccessorName) && {
      val (n, _) = accessedNode(s)
      s.owner.asClass.info.parents.exists(_.member(n).hasAltWith(d => isDirect(d.symbol) && d.symbol.signature.paramsSig == s.signature.paramsSig))
    }
  def isNode(s: Symbol)(using Context) = isDirect(s) || isAccessor(s)

  def nameFor(m: Symbol, suffix: String)(using Context): TermName =
    if !isAccessor(m) then (m.name.toString + suffix).toTermName
    else
      val (n, mix) = accessedNode(m)
      val n1 = (n.toString + suffix).toTermName
      val base = SuperAccessorName(if mix.isEmpty then n1 else ExpandPrefixName(n1, mix.toTermName))
      if m.owner.is(Trait) then base.expandedName(m.owner) else base

  def nodeInfo(tp: Type)(using Context): Type = tp match
    case pt: PolyType   => pt.derivedLambdaType(resType = pt.resType match { case l: LambdaType => nodeInfo(l); case r => MethodType(Nil, wrap(r.widenExpr)) })
    case mt: MethodType => mt.derivedLambdaType(resType = mt.resType match { case l: LambdaType => nodeInfo(l); case r => wrap(r) })
    case other          => MethodType(Nil, wrap(other.widenExpr))
  private def wrap(tp: Type)(using Context) = nodeCls.typeRef.appliedTo(tp.widen)

  /** The synthesized counterpart of node m; overloads are told apart by parameter signature. */
  def counterpart(m: Symbol, suffix: String)(using Context): Symbol =
    val alts = m.owner.info.decl(nameFor(m, suffix)).alternatives.map(_.symbol)
    if alts.sizeIs <= 1 then alts.headOption.getOrElse(NoSymbol)
    else 
      val sig = nodeInfo(m.info).signature.paramsSig
      val target = if m.name == m.targetName then nameFor(m, suffix).toString else m.targetName.toString + suffix
      alts.find(a => a.signature.paramsSig == sig && a.targetName.toString == target).getOrElse(NoSymbol)

/** What optimus_generatenodemethods does. foo$queued and foo$newNode are absent from TASTy and the API,
 *  but present on symbols loaded from earlier compilation runs. */
class GenNodeMethods(loom: Boolean) extends PluginPhase, IdentityDenotTransformer, InfoTransformer:
  self =>
  import tpd.*, Nodes.*
  val phaseName = "optimus_generatenodemethods"
  override val runsAfter = Set("postInlining")
  override val runsBefore = Set("staging")
  override def changesMembers = true
  override def transform(ref: SingleDenotation)(using Context): SingleDenotation = super[InfoTransformer].transform(ref)

  def transformInfo(tp: Type, sym: Symbol)(using Context): Type = tp match
    // Forcing annotations of the standard library from here is cyclic, and it has no nodes.
    case ci: ClassInfo if !sym.is(JavaDefined) && !sym.is(Package) && !sym.enclosingPackageClass.fullName.toString.startsWith("scala") =>
      val nodes = ci.decls.toList.filter(isNode)
      if nodes.isEmpty then tp
      else
        val ds = ci.decls.cloneScope
        for m <- nodes; suffix <- Suffixes do
          var flags = (m.flags & (AccessFlags | Deferred | Artifact)) | Method | Synthetic
          if m.is(Override) && m.allOverriddenSymbols.exists(isDirect) then flags |= Override
          val q = newSymbol(sym, nameFor(m, suffix), flags, nodeInfo(m.info), m.privateWithin, m.coord)
          if m.name != m.targetName && !isAccessor(m) then
            q.addAnnotation(Annotation(defn.TargetNameAnnot, Literal(Constant(m.targetName.toString + suffix)), m.span))
          ds.enter(q)
        ci.derivedClassInfo(decls = ds)
    case _ => tp

  override def transformTemplate(t: Template)(using Context): Tree =
    val cls = ctx.owner.enclosingClass.asClass
    val extra = t.body.collect { case d: ValOrDefDef if isNode(d.symbol) =>
      val m = d.symbol
      atPhase(self.next) {
        Suffixes.map { suffix =>
          val q = counterpart(m, suffix).asTerm
          assert(q.exists, i"no $suffix for $m")
          if q.is(Deferred) || isAccessor(m) then DefDef(q, EmptyTree).withSpan(d.span.focus)
          else DefDef(q, paramss =>
            if loom then Literal(Constant(null))
            else
              val call = paramss.filter(_.nonEmpty || m.info.stripPoly.isInstanceOf[MethodType]).foldLeft(This(cls).select(m): Tree) { (f, ps) =>
                if ps.headOption.exists(_.isType) then f.appliedToTypeTrees(ps)
                else f.appliedToArgs(ps.map(p => if p.tpe.widen.isRepeatedParam then seqToRepeated0(ref(p.symbol)) else p)) }
              New(nodeCls.typeRef.appliedTo(call.tpe.widen), call :: Nil)).withSpan(d.span.focus)
        }
      }
    }
    if extra.isEmpty then t else cpy.Template(t)(body = t.body ++ extra.flatten)

  /** opt.Api.asNode(x.foo(1)) stands in for node lifting: it becomes x.foo$queued(1). */
  override def transformApply(tree: Apply)(using Context): Tree = tree match
    case Apply(TypeApply(f, _), arg :: Nil) if f.symbol.name.toString == "asNode" => queued(arg).getOrElse(tree)
    case _ => tree

  private def seqToRepeated0(t: Tree)(using Context): Tree =
    Typed(t, TypeTree(t.tpe.widen))

  private def queued(t: Tree)(using Context): Option[Tree] =
    def go(t: Tree): Option[Tree] = t match
      case Apply(f, args)      => go(f).map(_.appliedToArgs(args))
      case TypeApply(f, targs) => go(f).map(_.appliedToTypeTrees(targs))
      case id: Ident if isNode(id.symbol) => desugarIdent(id) match { case s: Select => go(s); case _ => None }
      case Select(q, _) if isNode(t.symbol) => Some(q.select(counterpart(t.symbol, "$queued")).withSpan(t.span))
      case _ => None
    t match
      case Block(stats, e)        => queued(e).map(cpy.Block(t)(stats, _))
      case t @ Inlined(c, bs, e)  => queued(e).map(cpy.Inlined(t)(c, bs, _))
      case Typed(e, _)            => queued(e)
      case _ => atPhase(self.next) { go(t).map(_.ensureApplied) }

/** What optimus_constructors does for loom: tells the agent which calls are nodes and which methods are lifted lambdas.
 *  Runs last, since only then are lambda names and owners final. */
class LoomAnnotation extends PluginPhase:
  import tpd.*, Nodes.*
  val phaseName = "optimus_loom"
  override val runsAfter = Set("repeatableAnnotations")
  override val runsBefore = Set("genBCode")
  private def loomCls(using Context) = getClassIfDefined("opt.loom")
  private def liftCls(using Context) = getClassIfDefined("opt.nodeLiftA")

  override def transformTypeDef(td: TypeDef)(using Context): Tree =
    if td.isClassDef && loomCls.exists then
      // The agent finds nodes by the annotation on the method, but dotc drops it from the getter of a val.
      for s <- td.symbol.asClass.info.decls.toList if s.is(Method) && !isDirect(s) && atPhase(ctx.base.typerPhase.next)(isDirect(s)) do
        s.addAnnotation(Annotation(nodeAnnot.asClass, s.span))
      val nodes, immutables = collection.mutable.TreeSet[(String, String)]()
      val lambdas = collection.mutable.TreeSet[(String, Int)]()
      def bin(s: Symbol) = s.asClass.fullName.mangledString.replace('.', '/')
      def immutable(tp: Type) = tp.widen.classSymbol match
        case c if c.exists && !c.isPrimitiveValueClass => immutables += ((bin(c), ""))
        case _ =>
      val isEntity = getClassIfDefined("opt.Entity")
      new TreeTraverser:
        def traverse(t: Tree)(using Context) =
          t match
            case s: RefTree if s.symbol.exists && s.symbol.owner.isClass =>
              val (recv, qtp) = s match
                case Select(q, _) => (q.tpe.widen.classSymbol, q.tpe)
                case _ => (s.symbol.owner, s.symbol.owner.typeRef)
              if recv.derivesFrom(isEntity) then immutable(qtp)
              if atPhase(ctx.base.typerPhase.next)(isDirect(s.symbol)) || isAccessor(s.symbol) then
                nodes += ((bin(recv), s.symbol.name.mangledString))
                s.symbol.info.paramInfoss.flatten.foreach(immutable)
                immutable(s.symbol.info.finalResultType)
            case Apply(f, args) if f.symbol.is(Method) =>
              val params = atPhase(ctx.base.typerPhase.next)(f.symbol.paramSymss.flatten.filter(_.isTerm))
              if params.sizeCompare(args) == 0 then
                params.zip(args).foreach { (p, a) =>
                  if p.hasAnnotation(liftCls) then a.foreachSubTree {
                    case c: Closure => lambdas += ((c.meth.symbol.name.mangledString, c.sourcePos.point - c.source.startOfLine(c.sourcePos.point) + 1))
                    case _ =>
                  }
                }
            case _ =>
          traverseChildren(t)
      .traverse(td.rhs)
      if nodes.nonEmpty || lambdas.nonEmpty || td.symbol.asClass.info.decls.exists(s => isDirect(s)) then
        val cls = loomCls.asClass
        def strs(xs: Iterable[String]) = JavaSeqLiteral(xs.map(x => Literal(Constant(x))).toList, TypeTree(defn.StringType))
        val byName = Map[String, Tree](
          "nodes" -> strs(nodes.groupBy(_._1).toList.sortBy(_._1).flatMap((o, ms) => o :: ms.map(_._2).toList)),
          "immutables" -> strs(immutables.map(_._1)),
          "lambdas" -> strs(lambdas.map(_._1)),
          "lcn" -> JavaSeqLiteral(lambdas.toList.map(l => Literal(Constant(l._2))), TypeTree(defn.IntType)))
        val ctor = New(cls.typeRef).select(cls.primaryConstructor)
        val names = atPhase(ctx.base.typerPhase)(cls.primaryConstructor.info.paramNamess.flatten.map(_.toString))
        td.symbol.addAnnotation(Annotation(Apply(ctor, names.map(byName))))
    td
