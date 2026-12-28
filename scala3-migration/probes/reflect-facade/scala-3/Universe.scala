package optimus.reflect

import tastyquery.{Symbols as ts, Types as tt, Trees as tr, Names as tn, Contexts as tc, Constants as tk}
import tastyquery.Modifiers.TermSymbolKind
import java.lang.reflect.{InvocationTargetException, Modifier}
import java.nio.file.{FileSystems, Files, Path, Paths}
import java.util.concurrent.ConcurrentHashMap
import scala.reflect.NameTransformer

case class ScalaReflectionException(msg: String) extends Exception(msg)

def currentMirror: universe.Mirror = universe.defaultMirror

/** The part of scala.reflect.runtime.universe that Optimus uses, over TASTy, Scala 2 pickles and Java reflection. */
object universe:
  // ---- mirrors
  final class Mirror private[reflect] (val classLoader: ClassLoader):
    given ctx: tc.Context = Mirror.contextOf(classLoader)
    def classSymbol(c: Class[?]): ClassSymbol = new ClassSymbol(Binary.symbolOf(c), this)
    def staticClass(name: String): ClassSymbol = new ClassSymbol(found(s"class $name")(ctx.findStaticClass(name)), this)
    def staticModule(name: String): ModuleSymbol = staticModuleClass(name).module.asModule
    private def staticModuleClass(name: String) = new ClassSymbol(found(s"object $name")(ctx.findStaticModuleClass(name)), this)
    private def found[A](what: String)(a: => A): A =
      try a catch case e: tastyquery.Exceptions.MemberNotFoundException => throw ScalaReflectionException(s"$what not found.")
    def runtimeClass(t: Type): Class[?] = t.arrayElement match
      case Some(e) => java.lang.reflect.Array.newInstance(runtimeClass(e), 0).getClass
      case None => runtimeClass(t.erasure.typeSymbol.asClass)
    def runtimeClass(c: ClassSymbol): Class[?] = Binary.load(c.cls, classLoader)
    def reflectModule(m: ModuleSymbol): ModuleMirror = new ModuleMirror(m, this)
    def reflect(a: Any): InstanceMirror = new InstanceMirror(a, this)
  object Mirror:
    private val contexts = new ConcurrentHashMap[List[Path], tc.Context]
    private def paths(cl: ClassLoader): List[Path] = cl match
      case null => Nil
      case u: java.net.URLClassLoader => paths(u.getParent) ++ u.getURLs.map(x => Paths.get(x.toURI))
      case s if s eq ClassLoader.getSystemClassLoader =>
        System.getProperty("java.class.path").split(java.io.File.pathSeparator).toList.map(Paths.get(_))
      case other => paths(other.getParent)
    private[reflect] def contextOf(cl: ClassLoader): tc.Context =
      contexts.computeIfAbsent(paths(cl).filter(Files.exists(_)).distinct, ps =>
        val jrt = FileSystems.getFileSystem(java.net.URI.create("jrt:/")).getPath("modules")
        val modules = scala.util.Using.resource(Files.list(jrt))(_.toList.toArray(new Array[Path](_)).toList)
        tc.Context.initialize(LazyClasspath.read(modules ++ ps)))
  private val mirrors = new ConcurrentHashMap[ClassLoader, Mirror]
  def runtimeMirror(cl: ClassLoader): Mirror = mirrors.computeIfAbsent(cl, new Mirror(_))
  lazy val defaultMirror: Mirror = runtimeMirror(getClass.getClassLoader)

  final class ModuleMirror(m: ModuleSymbol, mirror: Mirror):
    def instance: Any =
      val c = mirror.runtimeClass(m.moduleClass.asClass)
      try c.getField("MODULE$").get(null)
      catch case _: NoSuchFieldException => throw ScalaReflectionException(s"${m.fullName} is an inner object, reflectModule cannot be called without its owner")
  final class InstanceMirror(instance: Any, mirror: Mirror):
    def symbol: ClassSymbol = mirror.classSymbol(instance.getClass)
    def reflectField(f: TermSymbol): FieldMirror = new FieldMirror(instance, f)
    def reflectMethod(m: MethodSymbol): MethodMirror = new MethodMirror(instance, m)
  private def classes(c: Class[?]): Iterator[Class[?]] = Iterator.iterate[Class[?]](c)(_.getSuperclass).takeWhile(_ != null)
  final class FieldMirror(instance: Any, f: TermSymbol):
    private lazy val field =
      val n = NameTransformer.encode(f.name.toString.trim)
      classes(instance.getClass).flatMap(_.getDeclaredFields.find(_.getName == n)).nextOption()
        .getOrElse(throw ScalaReflectionException(s"Scala field ${f.name} isn't represented as a Java field"))
    def get: Any = { field.setAccessible(true); field.get(instance) }
  final class MethodMirror(instance: Any, m: MethodSymbol):
    def apply(args: Any*): Any =
      val n = m.name.encodedName.toString
      val found = (classes(instance.getClass).flatMap(_.getDeclaredMethods) ++ instance.getClass.getMethods.iterator)
        .find(x => x.getName == n && x.getParameterCount == args.length && !x.isBridge)
        .getOrElse(throw ScalaReflectionException(s"no method $n"))
      found.setAccessible(true)
      found.invoke(instance, args.map(_.asInstanceOf[AnyRef])*)

  // ---- names
  sealed class Name(raw: String):
    def decodedName: Name = Name(NameTransformer.decode(raw))
    def encodedName: Name = Name(NameTransformer.encode(raw))
    override def toString: String = raw
    override def hashCode: Int = raw.hashCode
    override def equals(o: Any): Boolean = o match { case n: Name => n.toString == raw; case _ => false }
  final class TermName(raw: String) extends Name(raw)
  object TermName { def apply(s: String) = new TermName(s) }
  final class TypeName(raw: String) extends Name(raw)
  object TypeName { def apply(s: String) = new TypeName(s) }

  // ---- symbols. A Scala val is one TASTy symbol, but a getter and a field here, as in scala-reflect.
  private[reflect] enum Role { case Plain, Getter, Field }
  sealed abstract class Symbol(private[reflect] val sym: ts.Symbol, private[reflect] val mirror: Mirror, private[reflect] val role: Role):
    protected given ctx: tc.Context = mirror.ctx
    def name: Name
    def isTerm = false; def isType = false; def isClass = false; def isMethod = false
    def isModule = false; def isModuleClass = false; def isConstructor = false
    def asTerm: TermSymbol = cast(classOf[TermSymbol], "a term")
    def asType: TypeSymbol = cast(classOf[TypeSymbol], "a type")
    def asClass: ClassSymbol = cast(classOf[ClassSymbol], "a class")
    def asMethod: MethodSymbol = cast(classOf[MethodSymbol], "a method")
    def asModule: ModuleSymbol = cast(classOf[ModuleSymbol], "a module")
    private def cast[A](c: Class[A], what: String): A = if c.isInstance(this) then c.cast(this) else throw ScalaReflectionException(s"$this is not $what")
    def owner: Symbol = if sym.owner == null then NoSymbol else wrap(sym.owner, mirror)
    def fullName: String =
      def go(s: ts.Symbol): List[String] = s match
        case null => Nil
        case p: ts.PackageSymbol => if p.isRootPackage || isEmptyPkg(p) then Nil else p.fullName.toString.split('.').toList
        case s: ts.TermSymbol if s.isMethod => go(s.owner) // a parameter is named after its class, as in scala-reflect
        case s => go(s.owner) :+ plainName(s)
      (go(sym.owner) :+ name.toString.trim).map(NameTransformer.encode).mkString(".")
    def isStatic: Boolean = staticOwner(sym.owner)
    def isPublic: Boolean = sym match { case t: ts.TermOrTypeSymbol => t.isPublic && role != Role.Field; case _ => true }
    def isPrivate: Boolean = !isPublic
    def isAbstract = false
    def isJavaEnum = false
    def isFinal: Boolean = sym match { case t: ts.TermOrTypeSymbol => t.isFinalMember; case _ => false }
    def typeSignature: Type
    def info: Type = typeSignature
    def typeSignatureIn(site: Type): Type = typeSignature
    def companion: Symbol = NoSymbol
    def overrides: List[Symbol] = Nil
    def annotations: List[Annotation] = Annotations.on(this)
    override def equals(o: Any): Boolean = o match { case s: Symbol => (s.sym eq sym) && s.role == role; case _ => false }
    override def hashCode: Int = System.identityHashCode(sym) * 31 + role.ordinal
    override def toString: String = s"symbol $name"
  object NoSymbol extends Symbol(null, defaultMirror, Role.Plain):
    def name = TermName("<none>"); def typeSignature = NoType
    override def fullName = "<none>"; override def annotations = Nil; override def owner = this; override def isStatic = false

  sealed abstract class TypeSymbol(s: ts.TypeSymbol, m: Mirror) extends Symbol(s, m, Role.Plain):
    override def isType = true
    def toType: Type
  final class TypeMemberSymbol(s: ts.TypeSymbolWithBounds, m: Mirror) extends TypeSymbol(s, m):
    def name = TypeName(plainName(s))
    override def isAbstract = !s.declaredBounds.isInstanceOf[tt.TypeAlias]
    def typeSignature = new TypeBounds(s.declaredBounds, m)
    def toType = Type(s.localRef, m)
  final class ClassSymbol(private[reflect] val cls: ts.ClassSymbol, m: Mirror) extends TypeSymbol(cls, m):
    def name = TypeName(plainName(cls))
    override def isClass = true
    override def isModuleClass = cls.isModuleClass
    def isTrait = cls.isTrait
    def isCaseClass = cls.isCaseClass
    def isSealed = cls.openLevel == tastyquery.Modifiers.OpenLevel.Sealed
    override def isAbstract = cls.isAbstractClass || cls.isTrait
    override def isJavaEnum = cls.sourceLanguage == tastyquery.SourceLanguage.Java && cls.parentClasses.exists(_.name.toString == "Enum")
    override def isFinal = !cls.isModuleClass && cls.openLevel == tastyquery.Modifiers.OpenLevel.Final
    def module: Symbol = cls.moduleValue.fold(NoSymbol)(new ModuleSymbol(_, m))
    override def companion: Symbol =
      cls.companionClass.fold(NoSymbol)(c => if c.isModuleClass then new ClassSymbol(c, m).module else new ClassSymbol(c, m))
    def toType: Type = Type(if cls.typeParams.isEmpty then cls.localRef else cls.appliedRefInsideThis, m)
    def typeSignature: Type = new ClassInfoType(cls, m)
    def selfType: Type = Type(cls.selfType, m)
    // Pickles do not say which constructor is primary: it is the one whose parameters are the class's parameter fields.
    def primaryConstructor: Symbol =
      def params(c: MethodSymbol) = c.paramLists.flatten.map(_.name.toString.trim)
      val fields = cls.declarations.collect { case t: ts.TermSymbol if t.isParamAccessor => t.name.toString }.toSet
      val cs = constructors
      cs.find(c => params(c).toSet == fields).orElse(cs.headOption).getOrElse(NoSymbol)
    private[reflect] def constructors: List[MethodSymbol] = declared(cls, m).collect { case c: MethodSymbol if c.isConstructor => c }
    def baseClasses: List[Symbol] = cls.linearization.filterNot(_.name.toString == "Matchable").map(new ClassSymbol(_, m))
    def knownDirectSubclasses: Set[Symbol] = cls.sealedChildren.map {
      case c: ts.ClassSymbol => new ClassSymbol(c, m)
      case t: ts.TermSymbol => t.moduleClass.fold(wrap(t, m))(new ClassSymbol(_, m))
      case o => wrap(o, m)
    }.toSet

  sealed class TermSymbol(private[reflect] val term: ts.TermSymbol, m: Mirror, r: Role) extends Symbol(term, m, r):
    override def isTerm = true
    def isVal = role == Role.Field && term.kind == TermSymbolKind.Val
    def isVar = role == Role.Field && term.kind == TermSymbolKind.Var
    def isLazy = term.kind == TermSymbolKind.LazyVal
    def isParamWithDefault: Boolean = term.isParamWithDefault || term.name.isInstanceOf[tn.DefaultGetterName]
    def isGetter = role == Role.Getter
    // scala-reflect ends a field's name with a space when it also has a getter.
    def name: Name = TermName(plainName(term) + (if role == Role.Field && Members.hasGetter(term) then " " else ""))
    def typeSignature: Type = if term.isMethod then new MethodSignature(term, m) else Type(term.declaredType, m)
    override def typeSignatureIn(site: Type): Type = site.prefix.fold(typeSignature)(p => Type(term.typeAsSeenFrom(p), m))
    override def overrides: List[Symbol] = term.allOverriddenSymbols.collect { case t: ts.TermSymbol => Members.sameRole(t, m, role) }.flatten.toList
  final class MethodSymbol(t: ts.TermSymbol, m: Mirror, r: Role) extends TermSymbol(t, m, r):
    override def isMethod = true
    override def isConstructor = t.name == tn.nme.Constructor
    def isPrimaryConstructor = isConstructor && owner.asClass.primaryConstructor == this
    def isCaseAccessor = t.isCaseClassAccessor
    def paramLists: List[List[Symbol]] =
      if role == Role.Getter then Nil else t.paramSymss.collect { case Left(ps) => ps.map(new TermSymbol(_, m, Role.Plain)) }
    def returnType: Type = typeSignature.finalResultType
  final class ModuleSymbol(t: ts.TermSymbol, m: Mirror) extends TermSymbol(t, m, Role.Plain):
    override def isModule = true
    def moduleClass: Symbol = t.moduleClass.fold(NoSymbol)(new ClassSymbol(_, m))
    override def companion: Symbol = moduleClass.companion
    override def typeSignature: Type = moduleClass.typeSignature

  private def isEmptyPkg(p: ts.PackageSymbol) = p.name.toString == "<empty>"
  private def staticOwner(s: ts.Symbol): Boolean = s match
    case null => true
    case _: ts.PackageSymbol => true
    case c: ts.ClassSymbol => c.isModuleClass && staticOwner(c.owner)
    case _ => false
  private def classOfType(t: tt.Type)(using tc.Context): Option[ts.ClassSymbol] = t.dealias match
    case r: tt.TypeRef => r.optSymbol match
      case Some(c: ts.ClassSymbol) => Some(c)
      case Some(b: ts.TypeSymbolWithBounds) => classOfType(b.declaredBounds.high)
      case _ => None
    case a: tt.AppliedType => classOfType(a.tycon)
    case a: tt.AndType => classOfType(a.first)
    case p: tt.TypeProxy => classOfType(p.underlying)
    case _ => None
  private[reflect] def plainName(s: ts.Symbol): String = s.name match
    case c: tn.ObjectClassTypeName => c.underlying.toString
    case n => n.toString
  private[reflect] def wrap(s: ts.Symbol, m: Mirror): Symbol = s match
    case c: ts.ClassSymbol => new ClassSymbol(c, m)
    case t: ts.TypeSymbolWithBounds => new TypeMemberSymbol(t, m)
    case t: ts.TermSymbol => Members.views(t, m).head
    case p: ts.PackageSymbol => new PackageSymbol(p, m)
  final class PackageSymbol(p: ts.PackageSymbol, m: Mirror) extends Symbol(p, m, Role.Plain):
    def name = TermName(p.name.toString); def typeSignature = NoType
    override def owner: Symbol = if p.isRootPackage then NoSymbol else new PackageSymbol(p.owner.nn, m)

  private object Members:
    private def inClass(t: ts.TermSymbol) = t.owner.isClass
    def isJava(t: ts.TermSymbol) = t.sourceLanguage == tastyquery.SourceLanguage.Java
    def hasGetter(t: ts.TermSymbol): Boolean = inClass(t) && !t.isMethod && !isJava(t) && !privateThis(t)
    // Private members get no getter only when they are parameters that never became a member.
    def privateThis(t: ts.TermSymbol): Boolean = t.visibility == tastyquery.Modifiers.Visibility.PrivateThis
    def hasField(t: ts.TermSymbol)(using tc.Context): Boolean =
      !t.isMethod && t.kind != TermSymbolKind.LazyVal && !t.isAbstractMember && !t.owner.asClass.isTrait
    def views(t: ts.TermSymbol, m: Mirror): List[TermSymbol] =
      given tc.Context = m.ctx
      if t.isModuleVal then List(new ModuleSymbol(t, m))
      else if t.isMethod then List(new MethodSymbol(t, m, Role.Plain))
      else if !inClass(t) then List(new TermSymbol(t, m, Role.Plain))
      else if isJava(t) then List(new TermSymbol(t, m, Role.Field))
      else (if hasGetter(t) then List(new MethodSymbol(t, m, Role.Getter)) else Nil) ++ (if hasField(t) then List(new TermSymbol(t, m, Role.Field)) else Nil)
    def sameRole(t: ts.TermSymbol, m: Mirror, r: Role): Option[TermSymbol] = views(t, m).find(v => v.role == r || r != Role.Field && v.isMethod)
  // tasty-query keeps declarations in a hash map, so source order comes from the tree. Pickles have no tree.
  private def inOrder(c: ts.ClassSymbol)(using tc.Context): List[ts.TermOrTypeSymbol] =
    def start(s: ts.Symbol): Int = s.tree.fold(Int.MaxValue)(t => if t.pos.isUnknown then Int.MaxValue else t.pos.pointOffset)
    c.declarations.sortBy(start)
  private def declared(c: ts.ClassSymbol, m: Mirror): List[Symbol] =
    given tc.Context = m.ctx
    inOrder(c).flatMap {
      case t: ts.TermSymbol if c.isTrait && t.name == tn.nme.Constructor => Nil
      case t: ts.TermSymbol => Members.views(t, m)
      case p: ts.ClassTypeParamSymbol => Nil
      case s => List(wrap(s, m))
    }
  private def allMembers(c: ts.ClassSymbol, m: Mirror): List[Symbol] =
    given tc.Context = m.ctx
    val base = c.linearization.filterNot(_.name.toString == "Matchable")
    val seen = scala.collection.mutable.ListBuffer.empty[Symbol]
    for b <- base; s <- declared(b, m).reverse do
      val inherited = b ne c
      val hidden = inherited && (s.isConstructor || s.isPrivate) || seen.exists(o => (o.role == Role.Field) == (s.role == Role.Field) && overriddenBy(s, o, c))
      if !hidden then seen += s
    seen.toList
  private def overriddenBy(s: Symbol, o: Symbol, site: ts.ClassSymbol)(using tc.Context): Boolean = (s.sym, o.sym) match
    case (a: ts.TermSymbol, b: ts.TermSymbol) => s.role != Role.Field && a.name == b.name && (a eq b) || a.name == b.name && s.role != Role.Field && b.overrides(a)
    case (a: ts.TypeSymbol, b: ts.TypeSymbol) => a.name == b.name
    case _ => false

  // ---- types
  sealed class Type private[reflect] (private[reflect] val tpe: tt.TypeOrMethodic, private[reflect] val mirror: Mirror):
    protected given ctx: tc.Context = mirror.ctx
    private[reflect] def proper: Option[tt.Type] = tpe match { case t: tt.Type => Some(t); case _ => None }
    private[reflect] def prefix: Option[tt.Prefix] = proper
    private def map(f: tt.Type => tt.Type): Type = proper.fold(this)(t => Type(f(t), mirror))
    def dealias: Type = map(_.dealias)
    def widen: Type = map { case s: tt.SingletonType => s.underlying; case t => t }
    def <:<(o: Type): Boolean = (proper, o.proper) match
      case (Some(a), Some(b)) => a.isSubType(b)
      case _ => false
    def =:=(o: Type): Boolean = (proper, o.proper) match
      case (Some(a), Some(b)) => a.isSameType(b)
      case _ => false
    def typeSymbol: Symbol = proper.fold(NoSymbol)(t => symOf(t))
    private def symOf(t: tt.Type): Symbol = t.dealias match
      case _: tt.NothingType => ctx.defn.SyntacticNothingType.optSymbol.fold(NoSymbol)(wrap(_, mirror))
      case r: tt.TypeRef => r.optSymbol.fold(NoSymbol)(wrap(_, mirror))
      case a: tt.AppliedType => symOf(a.tycon)
      case p: tt.TypeProxy => symOf(p.underlying)
      case x => classOfType(x).fold(NoSymbol)(new ClassSymbol(_, mirror))
    def termSymbol: Symbol = proper match
      case Some(r: tt.TermRef) => r.optSymbol.fold(NoSymbol)(wrap(_, mirror))
      case _ => NoSymbol
    def typeArgs: List[Type] = proper match
      case Some(a: tt.AppliedType) => a.args.map(arg)
      case _ => Nil
    private def arg(a: tt.TypeOrWildcard): Type = a match
      case w: tt.WildcardTypeArg => new TypeBounds(w.bounds, mirror)
      case t: tt.Type => Type(t, mirror)
    def finalResultType: Type =
      def go(t: tt.TypeOrMethodic): tt.TypeOrMethodic = t match
        case m: tt.MethodType => go(m.resultType)
        case p: tt.PolyType => go(p.resultType)
        case o => o
      Type(go(tpe), mirror)
    def resultType: Type = finalResultType
    def paramLists: List[List[Symbol]] = tpe match
      case m: tt.MethodType =>
        m.paramNames.map(n => new ParamSymbol(n.toString, mirror)) :: Type(m.resultType, mirror).paramLists
      case p: tt.PolyType => Type(p.resultType, mirror).paramLists
      case _ => Nil
    private[reflect] def cls: Option[ts.ClassSymbol] = proper.flatMap(classOfType)
    def baseClasses: List[Symbol] = cls.fold(Nil)(new ClassSymbol(_, mirror).baseClasses)
    def baseType(s: Symbol): Type = (proper, s.sym) match
      case (Some(t), c: ts.ClassSymbol) => t.baseType(c).fold(NoType)(Type(_, mirror))
      case _ => NoType
    def members: List[Symbol] = cls.fold(Nil)(allMembers(_, mirror))
    def decls: List[Symbol] = cls.fold(Nil)(declared(_, mirror))
    def member(n: Name): Symbol = members.find(_.name == n).getOrElse(NoSymbol)
    def decl(n: Name): Symbol = decls.find(_.name == n).getOrElse(NoSymbol)
    def companion: Type = cls.flatMap(_.companionClass).fold(NoType)(new ClassSymbol(_, mirror).toType)
    private[reflect] def arrayElement: Option[Type] = proper.map(_.dealias) match
      case Some(a: tt.AppliedType) if cls.contains(ctx.defn.ArrayClass) => a.args.head match
        case w: tt.WildcardTypeArg => Some(Type(w.bounds.high, mirror))
        case e: tt.Type => Some(Type(e, mirror))
      case _ => None
    def erasure: Type = arrayElement.flatMap(_.erasure.proper) match
      case Some(e) => Type(ctx.defn.ArrayTypeOf(e), mirror)
      case None => cls.fold(this)(c => Type(c.localRef, mirror))
    override def toString: String = Show.tpe(tpe)
  object Type:
    private[reflect] def apply(t: tt.TypeOrMethodic, m: Mirror): Type = t match
      case r: tt.RepeatedType => new Type(m.ctx.findStaticClass("scala.collection.immutable.Seq").staticRef(using m.ctx).appliedTo(r.elemType)(using m.ctx), m)
      case b: tt.ByNameType => new Type(b.underlying(using m.ctx), m)
      case a: tt.AnnotatedType => apply(a.typ, m)
      case _ => new Type(t, m)
  object NoType extends Type(defaultMirror.ctx.defn.NothingType, defaultMirror)
  final class TypeBounds private[reflect] (b: tt.TypeBounds, m: Mirror) extends Type(b.high, m):
    def lo: Type = Type(b.low, m); def hi: Type = Type(b.high, m)
  object TypeRef:
    def unapply(t: Type): Option[(Type, Symbol, List[Type])] =
      def go(x: tt.Type): Option[(Type, Symbol)] = x match
        case r: tt.TypeRef => Some((r.prefix match { case p: tt.Type => Type(p, t.mirror); case _ => NoType }, t.typeSymbol))
        case a: tt.AppliedType => go(a.tycon)
        case _ => None
      t.proper.flatMap(go).map((p, s) => (p, s, t.typeArgs))
  object RefinedType:
    def unapply(t: Type): Option[(List[Type], List[Symbol])] = t.proper match
      case Some(a: tt.AndType) => Some((List(Type(a.first, t.mirror), Type(a.second, t.mirror)), Nil))
      case Some(r: tt.RefinedType) => Some((List(Type(r.parent, t.mirror)), Nil))
      case _ => None
  /** The declared shape of a class, as opposed to a reference to it. */
  sealed trait ClassInfoTypeApi { def parents: List[Type]; def decls: List[Symbol] }
  final class ClassInfoType(c: ts.ClassSymbol, m: Mirror) extends Type(c.localRef, m), ClassInfoTypeApi:
    override private[reflect] def prefix = Some(c.thisType)
    override private[reflect] def cls = Some(c)
    def parents = c.parents.map(Type(_, m))
  private[reflect] final class MethodSignature(t: ts.TermSymbol, m: Mirror) extends Type(t.declaredType, m):
    override def paramLists: List[List[Symbol]] = t.paramSymss.collect { case Left(ps) => ps.map(new TermSymbol(_, m, Role.Plain)) }
  final class ParamSymbol(n: String, m: Mirror) extends Symbol(null, m, Role.Plain):
    def name = TermName(n); def typeSignature = NoType; override def fullName = n
  object definitions:
    private def d = defaultMirror.ctx.defn
    lazy val AnyClass: ClassSymbol = new ClassSymbol(d.AnyClass, defaultMirror)
    lazy val AnyRefClass: ClassSymbol = new ClassSymbol(d.ObjectClass, defaultMirror)
    lazy val AnyValClass: ClassSymbol = new ClassSymbol(d.AnyValClass, defaultMirror)

  // ---- printing, in scala-reflect's style
  private object Show:
    private val short = Set("scala", "java.lang", "scala.Predef", "scala.collection.immutable", "scala.package")
    def tpe(t: Any): String = t match
      case r: tt.TypeRef => pre(r.prefix) + plain(r.name.toString)
      case r: tt.TermRef => pre(r.prefix) + r.name + ".type"
      case a: tt.AppliedType => tpe(a.tycon) + a.args.map { case w: tt.WildcardTypeArg => "_"; case x => tpe(x) }.mkString("[", ",", "]")
      case a: tt.AndType => tpe(a.first) + " with " + tpe(a.second)
      case t: tt.ThisType => tpe(t.tref) + ".this.type"
      case _: tt.NothingType => "Nothing"
      case x => String.valueOf(x)
    private def plain(s: String) = s.stripSuffix("$")
    private def pre(p: tt.Prefix): String = p match
      case p: tt.PackageRef => val n = p.fullyQualifiedName.toString; if short(n) || n == "" then "" else n + "."
      case t: tt.TermRef => if t.name.toString == "Predef" || t.name.toString == "package" then "" else pre(t.prefix) + t.name + "."
      case t: tt.ThisType => plain(tpe(t.tref)) + "."
      case t: tt.TypeRef => tpe(t) + "#"
      case _ => ""

  // ---- annotations
  sealed abstract class Tree { def tpe: Type = NoType; def symbol: Symbol = NoSymbol }
  final case class Constant(value: Any)
  final case class Literal(value: Constant) extends Tree { override def toString = value.value match { case s: String => "\"" + s + "\""; case v => String.valueOf(v) } }
  final case class Ident(name: Name) extends Tree { override def toString = name.toString }
  final case class Apply(fun: Tree, args: List[Tree])(override val tpe: Type) extends Tree { override def toString = s"new $tpe(${args.mkString(", ")})" }
  final case class NamedArg(lhs: Tree, rhs: Tree) extends Tree { override def toString = s"$lhs = $rhs" }
  final class RefTree(override val symbol: Symbol, text: String) extends Tree { override def toString = text }
  final class Annotation private[reflect] (val tree: Tree)
  private object Annotations:
    private val metas = Set("getter", "setter", "field", "param", "beanGetter", "beanSetter", "companionClass", "companionObject", "companionMethod")
    def on(s: Symbol): List[Annotation] =
      given tc.Context = s.mirror.ctx
      if s.sym == null then Nil
      else s.sym.annotations.filter(a => !a.symbol.fullNameOf.startsWith("scala.annotation.internal.") && targets(a, s)).map(a => new Annotation(tree(a.tree, s.mirror)))
    // Which half of a val an annotation lands on is set by its class's meta-annotations.
    private def targets(a: tastyquery.Annotations.Annotation, s: Symbol)(using tc.Context): Boolean = s.role match
      case Role.Plain => true
      case r =>
        val m = metaOf(a)
        if m.isEmpty then r == Role.Field && !s.sym.asTerm.isParamAccessor
        else r == Role.Getter && m("getter") || r == Role.Field && m("field")
    private def metaOf(a: tastyquery.Annotations.Annotation)(using tc.Context): Set[String] =
      a.symbol.annotations.map(_.symbol).filter(_.owner.fullNameOf == "scala.annotation.meta").map(_.name.toString).toSet & metas
    extension (s: ts.Symbol) private def fullNameOf: String = s match
      case null => ""
      case p: ts.PackageSymbol => p.fullName.toString
      case s => s.owner.fullNameOf + "." + plainName(s)
    private def tree(t: tr.TermTree, m: Mirror)(using tc.Context): Tree = t match
      case tr.Apply(f, args) =>
        val tp = f match
          case tr.Select(tr.New(tpt), _) => Type(tpt.toType, m)
          case tr.TypeApply(tr.Select(tr.New(tpt), _), _) => Type(tpt.toType, m)
          case _ => NoType
        Apply(ref(f, m), args.map(tree(_, m)))(tp)
      case tr.Literal(c) => Literal(Constant(value(c, m)))
      case tr.NamedArg(n, x) => NamedArg(Ident(TermName(n.toString)), tree(x, m))
      case tr.Block(_, e) => tree(e, m)
      case tr.Typed(e, _) => tree(e, m)
      case o => ref(o, m)
    private def value(c: tk.Constant, m: Mirror): Any = c.value match { case t: tt.Type => Type(t, m); case v => v }
    private def ref(t: tr.TermTree, m: Mirror)(using tc.Context): Tree =
      val s = t match { case r: tr.TermReferenceTree => r.symbolOption(m); case _ => NoSymbol }
      new RefTree(s, t match { case tr.Ident(n) => n.toString; case tr.Select(_, n) => n.toString; case o => o.getClass.getSimpleName })
    extension (r: tr.TermReferenceTree) private def symbolOption(m: Mirror)(using tc.Context): Symbol =
      try wrap(r.symbol, m) catch case _: tastyquery.Exceptions.MemberNotFoundException => NoSymbol

  // ---- class files
  private object Binary:
    def symbolOf(c: Class[?])(using ctx: tc.Context): ts.ClassSymbol =
      if c.isPrimitive then ctx.findTopLevelClass("scala." + (if c == classOf[Unit] then "Unit" else c.getName.capitalize))
      else if c.isArray then ctx.findTopLevelClass("scala.Array")
      else
        candidates(c).headOption.getOrElse(throw ScalaReflectionException(s"no symbol for $c"))
    // A class nested in an object names the companion class as its outer class, which may exist only in bytecode.
    private def candidates(c: Class[?])(using ctx: tc.Context): List[ts.ClassSymbol] =
      val outer = c.getDeclaringClass
      val simple = if outer == null then c.getName.substring(c.getName.lastIndexOf('.') + 1) else c.getName.stripPrefix(outer.getName).stripPrefix("$")
      val names = if simple.endsWith("$") then List(tn.moduleClassName(decode(simple.stripSuffix("$"))))
        else List(tn.typeName(decode(simple)), tn.moduleClassName(decode(simple)))
      def in(find: tn.TypeName => Option[ts.Symbol]) = names.flatMap(find(_)).collect { case k: ts.ClassSymbol => k }
      if outer == null then
        val pkg = ctx.findPackage(c.getPackageName)
        in(pkg.getDecl(_))
      else candidates(outer).flatMap(o => in(o.getDecl(_)))
    private def decode(s: String) = NameTransformer.decode(s)
    def nameOf(s: ts.ClassSymbol): String =
      val own = NameTransformer.encode(plainName(s)) + (if s.isModuleClass then "$" else "")
      s.owner match
        case p: ts.PackageSymbol => if isEmptyPkg(p) then own else p.fullName.toString + "." + own
        case o: ts.ClassSymbol => nameOf(o).stripSuffix("$") + "$" + own
        case _ => throw ScalaReflectionException(s"local class $s")
    private val primitives = List(classOf[Int], classOf[Long], classOf[Double], classOf[Float], classOf[Boolean], classOf[Byte], classOf[Short], classOf[Char], classOf[Unit])
      .map(c => (if c == classOf[Unit] then "scala.Unit" else "scala." + c.getName.capitalize) -> c).toMap
    def load(s: ts.ClassSymbol, cl: ClassLoader): Class[?] =
      val n = nameOf(s)
      primitives.getOrElse(n, if n == "scala.Any" || n == "scala.AnyVal" || n == "scala.AnyRef" then classOf[Object] else Class.forName(n, false, cl))

  // ---- type tags
  final class TypeTag[T] private[reflect] (enc: Enc):
    def in(m: Mirror): Type = Type(enc.resolve(using m.ctx), m)
    lazy val tpe: Type = in(defaultMirror)
    def mirror: Mirror = defaultMirror
  object TypeTag:
    def fromEnc[T](e: Enc): TypeTag[T] = new TypeTag[T](e)
    inline given materialize[T]: TypeTag[T] = ${ TagMacro.impl[T] }
  def typeTag[T](using t: TypeTag[T]): TypeTag[T] = t
  def typeOf[T](using t: TypeTag[T]): Type = t.tpe
