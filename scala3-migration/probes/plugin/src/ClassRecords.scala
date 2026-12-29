package probe

import dotty.tools.dotc.*
import core.*, Contexts.*, Symbols.*, Types.*, Flags.*, Constants.*, Decorators.*, NameOps.*
import Annotations.Annotation

/** Records on each stored entity, event and embeddable what storage would otherwise ask of Scala reflection. The format is described in
 *  optimus.platform.pickling.ClassDesc. The 2.13 plugin has to write the same text. */
class ClassRecords(nodes: Nodes):
  import ast.tpd.*, nodes.*
  private val Record = "optimus.platform.annotations.internal.ClassRecord"
  private val classAnnotations = List("entity", "event", "embeddable", "stored").map("optimus.platform." + _)
  private val memberAnnotations = List("optimus.platform.key", "optimus.platform.indexed", "optimus.platform.annotations.internal._projected")

  private def isRecorded(s: Symbol)(using Context) = isEntity(s) && isStored(s) || isEvent(s) || isEmbeddable(s)
  private def annot(s: Symbol, name: String)(using Context) = s.annotations.find(_.symbol.fullName.toString == name)

  def add(cls: ClassSymbol)(using Context): Unit =
    val annotation = getClassIfDefined(Record)
    val strings = atPhase(ctx.base.typerPhase.next)(record(cls))
    if annotation.exists && strings.nonEmpty then
      val value = JavaSeqLiteral(strings.map(s => Literal(Constant(s))), TypeTree(defn.StringType))
      cls.addAnnotation(Annotation(Apply(New(annotation.typeRef).select(annotation.primaryConstructor), value :: Nil)))

  private def record(cls: ClassSymbol)(using Context): List[String] =
    if !isRecorded(cls) then Nil
    else
      val kind = if isEntity(cls) then "entity" else if isEvent(cls) then "event" else "embeddable"
      val describe = new Describe(cls.typeParams)
      val members = if kind == "embeddable" then constructorParameters(cls, describe) else properties(cls, describe)
      val parents = cls.info.parents.filter(_.baseClasses.exists(isRecorded)).map(describe(_))
      val self = describe(cls.typeRef.appliedTo(cls.typeParams.map(_.typeRef)))
      val head = if self == fileName(cls) then kind else s"$kind:$self"
      (head :: annotationsOf(cls, classAnnotations)).mkString(" ") :: parents.mkString(" ") :: members

  private def properties(cls: ClassSymbol, describe: Describe)(using Context): List[String] =
    cls.info.decls.toList.filter(s => s.isTerm && !s.is(Synthetic) && s.info.paramInfoss.flatten.isEmpty)
      .sortBy(s => if s.span.exists then s.span.point else -1).flatMap { s =>
      if annot(s, "optimus.platform.backed").isDefined then Option.when(s.is(Method))(member(s, "b", describe))
      else if isStoredVal(s) then Some(member(s, "s", describe))
      else Option.when(annot(s, "optimus.platform.key").isDefined)(member(s, "c", describe))
    }

  private def constructorParameters(cls: ClassSymbol, describe: Describe)(using Context): List[String] =
    if cls.isOneOf(Trait | ModuleClass) then Nil
    else
      val first :: others = cls.primaryConstructor.paramSymss.filter(!_.exists(_.isType)).map(_.map(p => cls.info.decl(p.name).symbol)): @unchecked
      first.map(member(_, "s", describe)) ++ others.flatten.filter(s => s.exists && !s.isAllOf(PrivateLocal)).map(member(_, "x", describe))

  private def member(s: Symbol, role: String, describe: Describe)(using Context) =
    (s.name.unexpandedName.mangledString :: role :: describe(s.info.finalResultType.widenExpr) :: annotationsOf(s, memberAnnotations)
      ++ annotationsOf(s, List("optimus.platform.stored")).filter(_.endsWith("(childToParent=true)"))).mkString(" ")

  private def annotationsOf(s: Symbol, of: List[String])(using Context): List[String] =
    of.flatMap(n => annot(s, n).map(n -> _)).map { (name, a) =>
      val args = a.arguments.zip(a.symbol.primaryConstructor.info.paramNamess.flatten).flatMap {
        case (NamedArg(n, Literal(Constant(v: (Boolean | Int)))), _) => Some(s"$n=$v")
        case (Literal(Constant(v: (Boolean | Int))), n) => Some(s"$n=$v")
        case _ => None
      }
      name + (if args.isEmpty then "" else args.sorted.mkString("(", ",", ")"))
    }

  /** Writes what TypeDesc.of in core finds by reflection. Its macro for Scala 3 has the same rules. */
  private class Describe(typeParams: List[Symbol])(using Context):
    private val enumeration = requiredClass("scala.Enumeration")
    private val enumValue = enumeration.requiredClass("Value")

    def apply(tp: Type): String = describe(tp, Nil)

    private def describe(tp: Type, within: List[Symbol]): String = tp.widenDealias match
      case t @ (_: AndType | _: RefinedType) =>
        val parents = parentsOf(t)
        s"&${className(erasure(dominator(parents)))}${parents.map(describe(_, within)).mkString("(", ",", ")")}"
      case TypeBounds(low, high) => s"_(${describe(low, within)},${describe(high, within)})"
      case t if t.typeSymbol.isClass =>
        val args = t.argInfos
        val form = formOf(t)
        val existential = if form.isEmpty && args.exists(_.isInstanceOf[TypeBounds]) then "~" else ""
        existential + className(t.typeSymbol) + (if args.isEmpty then "" else args.map(describe(_, within)).mkString("[", ",", "]")) + form
      case t =>
        val s = t.typeSymbol
        if within.contains(s) then s"_|${fileName(erasure(t))}"
        else
          val TypeBounds(low, high) = s.info.bounds: @unchecked
          val bounds = s"_(${describe(low, s :: within)},${describe(high, s :: within)})"
          val index = typeParams.indexOf(s)
          if index >= 0 then s"#$index($bounds)" else bounds

    private def formOf(tp: Type): String = tp match
      case TypeRef(prefix, _) if tp.derivesFrom(enumValue) && prefix.derivesFrom(enumeration) => s"=${className(prefix.widen.classSymbol)}"
      case _ if tp.typeSymbol.isDerivedValueClass => s"^${nameOf(erasure(tp))}"
      case _ => ""

    private def parentsOf(tp: Type): List[Type] = tp.dealias match
      case AndType(a, b) => parentsOf(a) ++ parentsOf(b)
      case RefinedType(p, _, _) => parentsOf(p)
      case p => p :: Nil

    // The parent that 2.13 erases an intersection to
    private def dominator(parents: List[Type]): Type =
      val own = parents.filter(p => !parents.exists(q => q.typeSymbol != p.typeSymbol && q.baseClasses.contains(p.typeSymbol)))
      own.find(p => p.typeSymbol.isClass && !p.typeSymbol.is(Trait)).getOrElse(own.head)

    // The class that 2.13 erases a type to
    private def erasure(tp: Type): Symbol = tp.widenDealias match
      case t @ (_: AndType | _: RefinedType) => erasure(dominator(parentsOf(t)))
      case TypeBounds(_, high) => erasure(high)
      case t if t.typeSymbol.isDerivedValueClass =>
        erasure(t.memberInfo(transform.ValueClasses.valueClassUnbox(t.typeSymbol.asClass)).finalResultType)
      case t if t.typeSymbol == defn.AnyClass || t.typeSymbol == defn.AnyValClass => defn.ObjectClass
      case t if t.typeSymbol == defn.UnitClass => requiredClass("scala.runtime.BoxedUnit")
      case t if t.typeSymbol.isClass => t.typeSymbol
      case t => t.typeSymbol.info.bounds.hi match { case b if b.exists => erasure(b); case _ => defn.ObjectClass }

  private def className(cls: Symbol)(using Context) =
    val name = nameOf(cls)
    val file = fileName(cls)
    if file == name || hasNoClassFile(cls) then name else s"$name|$file"
  private def hasNoClassFile(cls: Symbol)(using Context) =
    cls == defn.AnyClass || cls == defn.AnyValClass || cls == defn.NothingClass || cls == defn.NullClass || cls == defn.ArrayClass || cls.isPrimitiveValueClass
  private def fileName(s: Symbol)(using Context) =
    val pkg = s.enclosingPackageClass
    (if pkg.isEmptyPackage then "" else pkg.fullName.mangledString + ".") + s.asClass.flatName.mangledString

  // The name that 2.13 gives to the class, because names are stored
  private def nameOf(cls: Symbol)(using Context): String =
    def path(s: Symbol): List[String] =
      if !s.exists || s.isEffectiveRoot then Nil
      else if s.is(Package) then s.fullName.mangledString.split('.').toList
      else if !s.isClass || s.isPackageObject then path(s.owner)
      else path(s.owner) :+ s.name.stripModuleClassSuffix.mangledString
    path(cls).mkString(".")
