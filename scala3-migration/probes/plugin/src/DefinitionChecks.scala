package probe

import dotty.tools.dotc.*
import ast.untpd, untpd.*
import core.*, Contexts.*, StdNames.*, Flags.*, Constants.*
import optimus.tools.scalacplugins.entity.reporter.OptimusErrors.*
import Alarms.alarm
import optimus.tools.scalacplugins.entity.reporter.OptimusNonErrorMessages.{COMPOUND_KEY_MUST_DEF, NODE_WITH_NONTWEAKABLE_VAL}

/** The rules that need only the annotations and modifiers of a definition. They run on the source, before the plugin adds to it, so that a
 *  mistake is reported as such and not as a type error in generated code. */
class DefinitionChecks(using Context) extends UntypedTreeTraverser:

  private def args(d: MemberDef, annot: String): Option[List[Tree]] = d.mods.annotations.collectFirst {
    case Apply(Select(New(t: RefTree), _), as) if t.name.toString == annot => as }
  private def has(d: MemberDef, annots: String*) = annots.exists(args(d, _).isDefined)
  private def constant(d: MemberDef, annot: String, name: String): Option[Any] =
    args(d, annot).flatMap(_.collectFirst { case NamedArg(n, v) if n.toString == name => v }).collect {
      case Literal(Constant(v)) => v
      case Number(digits, _) => digits.toIntOption.orNull
      case PrefixOp(Ident(n), Number(digits, _)) if n.toString == "-" => -digits.toInt }
  private def flag(d: MemberDef, annot: String, name: String) = constant(d, annot, name).contains(true)

  private def isEntity(d: MemberDef) = has(d, "entity")
  private def isEvent(d: MemberDef) = has(d, "event")
  private def isPrivateThis(d: MemberDef) = d.mods.isAllOf(PrivateLocal)
  private def isTweakable(d: MemberDef) = flag(d, "node", "tweak")
  private def isKeyed(d: MemberDef) = has(d, "key", "indexed")

  /** The class, object, method or block around the current tree. */
  private var owner: Tree = EmptyTree
  private def within(t: Tree)(op: => Unit): Unit = { val o = owner; owner = t; op; owner = o }

  override def traverse(tree: Tree)(using Context): Unit = tree match
    case cd @ TypeDef(_, t: Template) => checkClass(cd, t); within(cd)(members(cd, t))
    case md: ModuleDef => checkObject(md); within(md)(members(md, md.impl))
    case _: ValOrDefDef | _: Block => within(tree)(traverseChildren(tree))
    case _ => traverseChildren(tree)

  private def members(owner: MemberDef, t: Template)(using Context): Unit =
    val handlers = t.body.collect { case d: DefDef if d.name.toString.endsWith("_:=") => d.name.toString.stripSuffix("_:=") }.toSet
    for case d: ValOrDefDef <- t.constr.paramss.flatten ++ t.body do
      if isEntity(owner) || isEvent(owner) then entityMember(d, owner, handlers) else plainMember(d, owner)
    if isEntity(owner) || isEvent(owner) then checkKeysDiffer(t.constr.paramss.flatten.collect { case v: ValDef => v } ++ t.body.collect { case d: ValOrDefDef => d })
    for t <- t.constr.paramss.flatten ++ t.parents ++ t.body do traverse(t)

  private def checkClass(cd: TypeDef, t: Template): Unit =
    val local = owner match { case _: ValOrDefDef | _: Block => true; case _ => false }
    val concrete = !cd.mods.isOneOf(Trait | Abstract)
    if isEntity(cd) || isEvent(cd) then
      val kind = if isEvent(cd) then "event" else "entity"
      if isEntity(cd) && isEvent(cd) then alarm(EVENT_WITH_ENTITY(), cd.namePos)
      if cd.mods.is(Implicit) then alarm(ILLEGAL_IMPLICIT(kind), cd.namePos)
      for case v: ValDef <- t.constr.paramss.flatten do v.tpt match
        case PostfixOp(_, Ident(tpnme.raw.STAR)) => alarm(VARIADIC_CTOR_PARAM(v.name), v.namePos)
        case _ => ()
    if isEntity(cd) then
      if has(cd, "transient") then alarm(ENTITY_WITH_TRANSIENT(), cd.namePos)
      if cd.mods.is(Case) then alarm(ENTITY_WITH_CASE_CLASS(), cd.namePos)
      if local then alarm(METHOD_LOCAL_ENTITY(), cd.namePos)
      schemaVersion(cd, concrete)
    else if isEvent(cd) then
      if flag(cd, "event", "contained") && !concrete then alarm(ABSTRACT_CONTAINED_EVENT(), cd.namePos)
      if cd.mods.is(Case) then alarm(EVENT_WITH_CASE_CLASS(), cd.namePos)
      if has(cd, "transient") then alarm(EVENT_WITH_TRANSIENT(), cd.namePos)
      if local then alarm(METHOD_LOCAL_EVENT(), cd.namePos)
      if concrete && t.constr.paramss.sizeIs > 1 then alarm(EVENT_WITH_MULTI_ARGLIST(), cd.namePos)
    else if has(cd, "embeddable") && !cd.mods.isOneOf(Case | Trait | Abstract | Enum) then alarm(EMBEDDABLE_ONLY_WITH_CASE_CLASS(), cd.namePos)
    val constructors = t.constr :: t.body.collect { case d: DefDef if d.name == nme.CONSTRUCTOR => d }
    for c <- constructors if has(c, "node") do
      if !has(cd, "embeddable", "stable") then alarm(ONLY_ALLOW_NODE_FOR_EMBEDDABLE_CTOR(cd.name), c.namePos)
      for case d: DefDef <- t.body.find { case d: DefDef => d.name == nme.readResolve; case _ => false } do
        alarm(NO_READRESOLVE_OVERRIDDEN_IS_ALLOWED_IN_NODE_EMBEDDABLE(cd.name), d.namePos)
      if constructors.exists(!has(_, "node")) then alarm(ALL_EMBEDDABLE_CTOR_MUST_BE_NODE_IF_ONE_IS_NODE(cd.name), c.namePos)

  private def checkObject(md: ModuleDef): Unit =
    if isEvent(md) then alarm(EVENT_WITH_OBJECT(), md.namePos)
    if isEntity(md) then
      if has(md, "transient") then alarm(ENTITY_WITH_TRANSIENT(), md.namePos)
      if has(md, "inline") then alarm(INLINE_WITH_ENTITY(), md.namePos)
      schemaVersion(md, concrete = true)
    if has(md, "embeddable") then
      if isEntity(md) then alarm(EMBEDDABLE_AND_ENTITY(), md.namePos)
      if !md.mods.is(Case) then alarm(EMBEDDABLE_ONLY_WITH_CASE_OBJECT(), md.namePos)

  private def schemaVersion(d: MemberDef, concrete: Boolean): Unit = constant(d, "entity", "schemaVersion") match
    case Some(v: Int) if v < 0 => alarm(NEG_SCHEMA_VERSION(), d.namePos)
    case Some(v: Int) if v > 0 =>
      if d.isInstanceOf[ModuleDef] then alarm(ENTITY_OBJ_WITH_SCHEMA_VERSION(), d.namePos)
      else if !has(d, "stored") then alarm(TRANSIENT_ENTITY_WITH_SCHEMA_VERSION(), d.namePos)
      else if !concrete then alarm(ABSTRACT_ENTITY_WITH_SCHEMA_VERSION(), d.namePos)
    case _ => ()

  /** Two keys or indexes with the same content would be two names for one thing. */
  private def checkKeysDiffer(ds: List[ValOrDefDef]): Unit =
    def names(ts: List[Tree]) = ts.collect { case Ident(n) => n }.toSet
    def same(other: ValOrDefDef, a: Tree, b: Tree): Boolean = (a, b) match
      case (Select(q, n), Select(r, m)) => n == m && same(other, q, r)
      case (Ident(n), Ident(m)) => n == m
      case (Ident(n), EmptyTree) => n == other.name
      case (Tuple(as), Tuple(bs)) => names(as).subsetOf(names(bs))
      case (Apply(Select(q, n), as), Apply(Select(r, m), bs)) => n == m && n.toString == "map" && same(other, q, r) && as.corresponds(bs)(same(other, _, _))
      case (Function(ps, a), Function(qs, b)) => ps.corresponds(qs) { case (p: ValDef, q: ValDef) => p.name == q.name; case _ => false } && same(other, a, b)
      case (Parens(a), b) => same(other, a, b)
      case (a, Parens(b)) => same(other, a, b)
      case _ => false
    def named(d: ValOrDefDef) = s"${if has(d, "key") then "@key" else "@indexed"} ${d.name}"
    for case d: DefDef <- ds if isKeyed(d); o <- ds if o.name != d.name && isKeyed(o) && same(o, d.rhs, o.rhs) do
      alarm(UNSUPPORTED_INDEX_KEY_REFERENCE(s"${named(d)} reference to ${named(o)} is not allowed."), d.namePos)

  private def params(d: ValOrDefDef) = d match { case d: DefDef => d.paramss.flatten.collect { case v: ValDef => v }; case _ => Nil }
  private def typeParams(d: ValOrDefDef) = d match { case d: DefDef => d.paramss.flatten.collect { case t: TypeDef => t }; case _ => Nil }

  private def entityMember(d: ValOrDefDef, cls: MemberDef, handlers: Set[String]): Unit =
    val event = isEvent(cls)
    val pos = d.namePos
    if has(d, "key") && has(d, "indexed") then alarm(NO_MULTIPLE_INDEX(d.name), pos)
    if isTweakable(d) && has(d, "scenarioIndependent") then alarm(SCENARIO_INDEPENDENT_CANT_TWEAK(), pos)
    if isKeyed(d) then
      if cls.isInstanceOf[ModuleDef] then alarm(KEY_INDEX_IN_OBJ_ENTITY(), pos)
      else if !event && !has(cls, "stored") then alarm(NON_STORED_KEY_INDEX(), pos)
      if event && flag(d, "indexed", "unique") then alarm(UNIQUE_INDEX_OF_EVENT(cls.name), pos)
      if d.mods.is(Override) then alarm(NO_INDEX_OVERRIDE(), pos)
      d.rhs match
        case Tuple(as) => d match
          case _: ValDef => alarm(COMPOUND_KEY_MUST_DEF(), pos)
          case _ => for a <- as if !a.isInstanceOf[Ident | Select | Apply] do alarm(UNSUPPORTED_KEY_INDEX_SPEC(a.show), a.srcPos)
        case _ => ()
      if event && has(d, "indexed") && d.mods.is(Private) then alarm(NO_PRIVATE_EVENT_INDEX(), pos)
    d match
      case d: ValDef =>
        if has(d, "job") then alarm(JOB_WITH_VAL(), pos)
        if d.mods.is(Lazy) then alarm(LAZY_VAL_IN_DEFINITION(if event then "event" else "entity"), pos)
        if event && has(d, "node") then alarm(NONENTITY_NODE_WITH_VAL(), pos)
        if has(d, "handle") then alarm(HANDLER_WITH_VAL(), pos)
        if has(d, "impure") then alarm(IMPURE_WITH_VAL(), pos)
        if has(d, "givenRuntimeEnv", "givenAnyRuntimeEnv") then alarm(GIVEN_RUNTIME_ENV_MISUSE(), pos)
        if has(d, "async") then alarm(ASYNC_WITH_VAL(), pos)
        if has(d, "backed") then alarm(BACKED_VAL(), pos)
        if args(d, "stored").exists(_.exists { case NamedArg(n, _) => n.toString == "projected"; case _ => false }) then alarm(STORED_PROJECTED_INVALID_VAL(), pos)
        if has(d, "stored") && isPrivateThis(d) then alarm(STORED_WITH_PRIVATE(), pos)
        val isStored = (has(cls, "stored") || has(d, "stored")) && !isPrivateThis(d) && !has(d, "transient")
        if !event && (has(d, "node") || isStored) then
          if isPrivateThis(d) then alarm(if d.mods.is(ParamAccessor) then NODE_WITH_FORMAL_PARAM() else NODE_WITH_PRIVATE_VAL(), pos)
          if d.mods.is(Mutable) then alarm(NODE_WITH_VAR(), pos)
          if has(d, "node") && !isTweakable(d) && d.mods.is(Final) then alarm(NODE_WITH_NONTWEAKABLE_VAL(), pos)
          if has(d, "node") && handlers(d.name.toString) then alarm(NODE_WITH_TWEAKHANDLER(), pos)
          if isKeyed(d) && has(d, "node") && (isTweakable(d) || constant(d, "node", "tweak").isEmpty && !d.mods.is(Final) && !cls.mods.is(Final)) then
            alarm(KEY_INDEX_MUST_STABLE(), pos)
        else if d.mods.is(Mutable) then alarm(VAR_IN_ENTITY(if event then "event" else "entity"), pos)
        if isKeyed(d) && isPrivateThis(d) then alarm(KEY_INDEX_WITH_PRIVATE(), pos)
        if isKeyed(d) && flag(d, "stored", "childToParent") then alarm(CHILD_PARENT_WITH_KEY_INDEX(), pos)
      case d: DefDef if d.name != nme.CONSTRUCTOR =>
        anyDef(d, cls)
        if has(d, "givenAnyRuntimeEnv") || has(d, "givenRuntimeEnv") && !has(d, "node") then alarm(GIVEN_RUNTIME_ENV_MISUSE(), pos)
        if isKeyed(d) && has(d, "node", "async") then alarm(KEY_INDEX_DEF_CANNOT_BE_ASYNC(), pos)
        if isKeyed(d) && d.rhs.isEmpty && (has(d, "key") || flag(d, "indexed", "unique")) then alarm(KEY_CANNOT_BE_ABSTRACT(), pos)
        if has(d, "node") && isPrivateThis(d) then alarm(NODE_WITH_PRIVATE_DEF(), pos)
        if isTweakable(d) && typeParams(d).nonEmpty then alarm(TWEAKNODE_WITH_GENERIC_TYPE(), pos)
        if has(d, "node") && params(d).sizeIs > 21 then alarm(NODE_ARITY_LIMIT(), pos)
        if has(d, "elevated") then alarm(ELEVATED_WITH_ENTITY_OR_EVENT(if event then "event" else "entity"), pos)
        if has(d, "backed") then
          if !has(cls, "stored") then alarm(BACKED_IN_TRANSIENT(), pos)
          if !isTweakable(d) then alarm(BACKED_WITH_NODE(), pos)
          if has(d, "transient") then alarm(BACKED_WITH_TRANSIENT(), pos)
          if params(d).nonEmpty then alarm(BACKED_WITH_PARAMETERS(), pos)
          if handlers(d.name.toString) then alarm(BACKED_WITH_TWEAKHANDLER(), pos)
        if has(d, "reified") && typeParams(d).nonEmpty then alarm(REIFIED_WITH_TYPEARGS(), pos)
        if has(d, "projected") then
          if has(d, "reified") then alarm(PROJECTED_WITH_REIFIED(), pos)
          if has(d, "handle") then alarm(PROJECTED_WITH_HANDLER(), pos)
          if d.paramss.nonEmpty then alarm(PROJECTED_MUST_PARAMLESS_DEF(), pos)
          val isPath = d.rhs match { case _: Ident | Select(_: This, _) => isKeyed(d); case _: Select => true; case _: Tuple => isKeyed(d); case _ => false }
          if !isPath then alarm(PROJECTED_INVALID_DEF(), pos)
      case _ => ()

  private def plainMember(d: ValOrDefDef, cls: MemberDef): Unit =
    val pos = d.namePos
    val lazyAsync = d.mods.is(Lazy) && has(d, "async") && has(d, "givenAnyRuntimeEnv")
    if has(d, "job") && d.isInstanceOf[ValDef] then alarm(JOB_WITH_VAL(), pos)
    else if lazyAsync then { if d.rhs.isEmpty then alarm(NO_DEFERRED_LAZY_VALS(), pos) }
    else if has(d, "givenRuntimeEnv") then alarm(ILLEGAL_ANNOTATION("givenRuntimeEnv", "on non-property members"), pos)
    else if has(d, "givenAnyRuntimeEnv") then alarm(GIVEN_RUNTIME_ENV_MISUSE(), pos)
    else if has(d, "backed") then alarm(BACKED_IN_NON_ENTITY(), pos)
    else d match
      case d: ValDef =>
        if has(d, "async") then alarm(ASYNC_WITH_VAL(), pos)
        if has(d, "node") then alarm(NONENTITY_NODE_WITH_VAL(), pos)
        if has(d, "impure") then alarm(IMPURE_WITH_VAL(), pos)
      case d: DefDef if d.name != nme.CONSTRUCTOR =>
        anyDef(d, cls)
        if isTweakable(d) then alarm(TWEAKNODE_IN_NON_ENTITY(), pos)
      case _ => ()

  private def anyDef(d: DefDef, cls: MemberDef): Unit =
    val pos = d.namePos
    if has(d, "job") then
      if !cls.isInstanceOf[ModuleDef] || isEntity(cls) then alarm(JOB_ENTITY_OR_NONOBJECT(), pos)
      if !has(d, "node", "async") then alarm(JOB_WITHOUT_NODE_ASYNC(), pos)
    if has(d, "stored") then alarm(STORED_WITH_DEF(), pos)
    if has(d, "impure") then
      if has(d, "handle") then alarm(IMPURE_WITH_HANDLER(), pos)
      if has(d, "entersGraph") then alarm(IMPURE_WITH_ENTERSGRAPH(), pos)
