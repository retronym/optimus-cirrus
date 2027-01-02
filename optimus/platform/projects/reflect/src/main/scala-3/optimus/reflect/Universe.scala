/*
 * Morgan Stanley makes this available to you under the Apache License, Version 2.0 (the "License").
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0.
 * See the NOTICE file distributed with this work for additional information regarding copyright ownership.
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package optimus.reflect

import tastyquery.{Symbols as ts, Types as tt, Trees as tr, Names as tn, Contexts as tc, Constants as tk}
import tastyquery.Modifiers.{TermSymbolKind, Visibility}
import java.lang.reflect.{InvocationTargetException, Modifier}
import java.nio.file.{FileSystems, Files, Path, Paths}
import java.util.concurrent.ConcurrentHashMap
import scala.reflect.NameTransformer

type JavaUniverse = universe.type
/** A mirror of the class loader of the class that calls this, as in scala.reflect.runtime. */
inline def currentMirror: universe.Mirror = ${ TagMacro.currentMirror }

/** The part of scala.reflect.runtime.universe that Optimus uses, over TASTy, Scala 2 pickles and Java reflection. */
object universe:
  // ---- mirrors
  type JavaMirror = Mirror
  final class Mirror private[reflect] (val classLoader: ClassLoader, context: tc.Context):
    /** Runs a query. Two threads that load the same package in tasty-query 1.9 can miss classes that exist (tasty-query PR 484), so
      * queries run one at a time, and this is the only way to get a Context.
      *
      * To avoid deadlocks, a query must not run user code, nor read a lazy val or object that takes the lock when it is initialised. */
    private[reflect] def query[A](body: tc.Context ?=> A): A =
      Mirror.lock.lock()
      try body(using context) finally Mirror.lock.unlock()
    private[reflect] def nothing: tt.NothingType = context.defn.NothingType
    def classSymbol(c: Class[?]): ClassSymbol = query(Binary.symbolOf(c)) match
      case Some(s) => new ClassSymbol(s, this)
      case None if Binary.unsigned(c) => new BytecodeClass(c, this)
      case None => throw ScalaReflectionException(s"no symbol for $c")
    def staticClass(name: String): ClassSymbol = new ClassSymbol(found(s"class $name")(_.findStaticClass(name)), this)
    def staticModule(name: String): ModuleSymbol = staticModuleClass(name).module.asModule
    private def staticModuleClass(name: String) = new ClassSymbol(found(s"object $name")(_.findStaticModuleClass(name)), this)
    private def found[A](what: String)(find: tc.Context => A): A =
      try query(find(summon)) catch case e: tastyquery.Exceptions.MemberNotFoundException => throw ScalaReflectionException(s"$what not found.")
    def runtimeClass(t: Type): Class[?] = t match
      case e: ExistentialType => runtimeClass(e.underlying)
      case r: TypeRef => r.sym match
        case c: ClassSymbol if isArray(c.cls) && r.typeArgs.nonEmpty => java.lang.reflect.Array.newInstance(runtimeClass(r.typeArgs.head), 0).getClass
        case c: ClassSymbol => runtimeClass(c)
        case a: TypeMemberSymbol if r.dealias.proper.exists(_.isInstanceOf[tt.NothingType]) => throw new ClassNotFoundException("scala.Nothing")
        case a: TypeMemberSymbol if a.isAliasType => runtimeClass(r.dealias)
        case _ => noClass(t)
      case s: SingleType => s.sym match
        case o: ModuleSymbol => runtimeClass(o.moduleClass.asClass)
        case _ => noClass(t)
      case _ => noClass(t)
    private def isArray(c: ts.ClassSymbol) = query(c == summon[tc.Context].defn.ArrayClass)
    private def noClass(t: Type) = throw new NoClassDefFoundError(s"no Java class corresponding to $t found")
    def runtimeClass(c: ClassSymbol): Class[?] = c match
      case b: BytecodeClass => b.binary
      case _ => Binary.load(c.cls, classLoader)
    def reflectModule(m: ModuleSymbol): ModuleMirror = new ModuleMirror(m, this)
    def reflect(a: Any): InstanceMirror = new InstanceMirror(a, this)
    def reflectClass(c: ClassSymbol): ClassMirror = new ClassMirror(c, this)
    def constructorToJava(m: MethodSymbol): java.lang.reflect.Constructor[?] =
      val c = runtimeClass(m.owner.asClass)
      val outer = if c.getDeclaringClass != null && !Modifier.isStatic(c.getModifiers) then 1 else 0
      Overload.pick(m, this, c.getDeclaredConstructors.toList)(_.getParameterTypes.toList.drop(outer)).getOrElse(throw ScalaReflectionException(s"no constructor $m in $c"))
  object Mirror:
    /** Shared by all mirrors, as in scala-reflect, because a query can compare types of two mirrors. Not a monitor: that would pin a virtual thread. */
    private val lock = new java.util.concurrent.locks.ReentrantLock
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
  def runtimeMirror(cl: ClassLoader): Mirror = mirrors.computeIfAbsent(cl, c => new Mirror(c, Mirror.contextOf(c)))
  lazy val defaultMirror: Mirror = runtimeMirror(getClass.getClassLoader)

  final class ModuleMirror(m: ModuleSymbol, mirror: Mirror):
    def instance: Any =
      val c = mirror.runtimeClass(m.moduleClass.asClass)
      try c.getField("MODULE$").get(null)
      catch case _: NoSuchFieldException => throw ScalaReflectionException(s"${m.fullName} is an inner object, reflectModule cannot be called without its owner")
  final class InstanceMirror(instance: Any, mirror: Mirror):
    def symbol: ClassSymbol = mirror.classSymbol(instance.getClass)
    def reflectField(f: TermSymbol): FieldMirror = new FieldMirror(instance, f)
    def reflectMethod(m: MethodSymbol): MethodMirror = new InstanceMethodMirror(instance, m)
  final class ClassMirror(val symbol: ClassSymbol, mirror: Mirror):
    def reflectConstructor(m: MethodSymbol): MethodMirror = new ConstructorMirror(m, mirror.constructorToJava(m))
  sealed abstract class MethodMirror:
    def symbol: MethodSymbol
    def apply(args: Any*): Any
  private object Overload:
    /** The candidate with m's erased parameters. By-name parameters erase differently, so a lone candidate of the right length will do. */
    def pick[E](m: MethodSymbol, mirror: Mirror, cs: List[E])(params: E => List[Class[?]]): Option[E] =
      val own = m.paramLists.flatten
      lazy val erased = own.map(p => mirror.runtimeClass(p.typeSignature.erasure))
      cs.filter(params(_).length == own.length) match
        case List(c) => Some(c)
        case cs => cs.find(params(_) == erased)
  /** Values of a value class cross the reflective API boxed, but are stored and passed as the value inside. */
  private object ValueClass:
    private def of(t: Type) = t.typeSymbol match { case c: ClassSymbol if c.isDerivedValueClass => Some(t.mirror.runtimeClass(c)); case _ => None }
    def box(t: Type, v: Any): Any = of(t).fold(v)(c => { val k = c.getDeclaredConstructors.head; k.setAccessible(true); k.newInstance(v.asInstanceOf[AnyRef]) })
    def unbox(t: Type, v: Any): AnyRef = of(t).fold(v)(c => { val f = c.getDeclaredFields.head; f.setAccessible(true); f.get(v) }).asInstanceOf[AnyRef]
    def args(m: MethodSymbol, as: Seq[Any]): Seq[AnyRef] =
      val ps = m.paramLists.flatten
      if ps.length == as.length then ps.zip(as).map((p, a) => unbox(p.typeSignature, a)) else as.map(_.asInstanceOf[AnyRef])
  final class ConstructorMirror(val symbol: MethodSymbol, c: java.lang.reflect.Constructor[?]) extends MethodMirror:
    def apply(args: Any*): Any = { c.setAccessible(true); c.newInstance(ValueClass.args(symbol, args)*) }
  private def classes(c: Class[?]): Iterator[Class[?]] = Iterator.iterate[Class[?]](c)(_.getSuperclass).takeWhile(_ != null)
  final class FieldMirror(instance: Any, f: TermSymbol):
    private lazy val field =
      val n = NameTransformer.encode(f.name.toString.trim)
      classes(instance.getClass).flatMap(_.getDeclaredFields.find(_.getName == n)).nextOption()
        .getOrElse(throw ScalaReflectionException(s"Scala field ${f.name} isn't represented as a Java field"))
    def get: Any = { field.setAccessible(true); ValueClass.box(f.typeSignature, field.get(instance)) }
  final class InstanceMethodMirror(instance: Any, m: MethodSymbol) extends MethodMirror:
    def symbol = m
    def apply(args: Any*): Any =
      val n = m.name.encodedName.toString
      val named = (classes(instance.getClass).flatMap(_.getDeclaredMethods) ++ instance.getClass.getMethods.iterator).filter(x => x.getName == n && !x.isBridge).toList
      // An override in a subclass comes first and has the same parameters.
      val found = Overload.pick(m, m.mirror, named.distinctBy(_.getParameterTypes.toList))(_.getParameterTypes.toList).getOrElse(throw ScalaReflectionException(s"no method $n"))
      found.setAccessible(true)
      ValueClass.box(m.returnType, found.invoke(instance, ValueClass.args(m, args)*))

  // ---- names
  sealed class Name(raw: String):
    def decodedName: Name = Name(NameTransformer.decode(raw))
    def encodedName: Name = Name(NameTransformer.encode(raw))
    override def toString: String = raw
    override def hashCode: Int = raw.hashCode
    override def equals(o: Any): Boolean = o match { case n: Name => n.toString == raw && n.getClass == getClass; case _ => false }
  final class TermName(raw: String) extends Name(raw):
    override def decodedName: TermName = new TermName(NameTransformer.decode(raw))
    override def encodedName: TermName = new TermName(encoded(raw))
  object TermName { def apply(s: String) = new TermName(s); def unapply(n: TermName): Some[String] = Some(n.toString) }
  final class TypeName(raw: String) extends Name(raw):
    override def decodedName: TypeName = new TypeName(NameTransformer.decode(raw))
    override def encodedName: TypeName = new TypeName(encoded(raw))
  object TypeName { def apply(s: String) = new TypeName(s); def unapply(n: TypeName): Some[String] = Some(n.toString) }
  object termNames { val CONSTRUCTOR: TermName = TermName("<init>"); val EMPTY: TermName = TermName("") }
  // Scala 2 keeps names encoded, TASTy keeps them as written.
  private def encoded(n: String): String = if n.startsWith("<") && n.endsWith(">") then n else NameTransformer.encode(n)

  // ---- symbols. A Scala val is one TASTy symbol, but a getter and a field here, as in scala-reflect.
  private[reflect] enum Role { case Plain, Getter, Field }
  sealed abstract class Symbol(private[reflect] val sym: ts.Symbol, private[reflect] val mirror: Mirror, private[reflect] val role: Role):
    protected def query[A](body: tc.Context ?=> A): A = mirror.query(body)
    def name: Name
    def isTerm = false; def isType = false; def isClass = false; def isMethod = false
    def isModule = false; def isModuleClass = false; def isConstructor = false
    def isPackageClass: Boolean = sym != null && sym.isPackage
    def asTerm: TermSymbol = cast(classOf[TermSymbol], "a term")
    def asType: TypeSymbol = cast(classOf[TypeSymbol], "a type")
    def asClass: ClassSymbol = cast(classOf[ClassSymbol], "a class")
    def asMethod: MethodSymbol = cast(classOf[MethodSymbol], "a method")
    def asModule: ModuleSymbol = cast(classOf[ModuleSymbol], "a module")
    def isOverloaded = false
    def alternatives: List[Symbol] = List(this)
    def isImplicit = sym match { case t: ts.TermSymbol => t.isImplicit || t.isGivenOrUsing; case _ => false }
    def isSynthetic = sym match { case t: ts.TermOrTypeSymbol => t.isSynthetic; case _ => false }
    def infoIn(site: Type): Type = typeSignatureIn(site)
    private def cast[A](c: Class[A], what: String): A = if c.isInstance(this) then c.cast(this) else throw ScalaReflectionException(s"$this is not $what")
    def owner: Symbol = if sym.owner == null then NoSymbol else wrap(sym.owner, mirror)
    def fullName: String =
      def go(s: ts.Symbol): List[String] = s match
        case null => Nil
        case p: ts.PackageSymbol => if p.isRootPackage || isEmptyPkg(p) then Nil else p.fullName.toString.split('.').toList
        case c: ts.ClassSymbol if c.isModuleClass && c.owner.isPackage && (plainName(c) == "package" || plainName(c).endsWith("$package")) => go(c.owner)
        case s: ts.TermSymbol if s.isMethod => go(s.owner) // a parameter is named after its class, as in scala-reflect
        case s => go(s.owner) :+ plainName(s)
      (go(sym.owner) :+ name.toString.trim).map(encoded).mkString(".")
    def isStatic: Boolean = staticOwner(sym.owner)
    private def isScalaField = role == Role.Field && !Members.isJava(sym.asTerm)
    def isPublic: Boolean = sym match { case t: ts.TermOrTypeSymbol => t.isPublic && !isScalaField; case _ => true }
    // private[p] is not private, only not public.
    def isPrivate: Boolean = sym match { case t: ts.TermOrTypeSymbol => isScalaField || t.visibility == Visibility.Private || t.visibility == Visibility.PrivateThis; case _ => false }
    def isProtected: Boolean = sym match { case t: ts.TermOrTypeSymbol => t.visibility == Visibility.Protected || t.visibility == Visibility.ProtectedThis || t.visibility.isInstanceOf[Visibility.ScopedProtected]; case _ => false }
    def isAbstract: Boolean = sym match { case t: ts.TermSymbol => t.isAbstractMember; case _ => false }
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
    def isAliasType = false
    def isAbstractType = false
    def isExistential = false
    def typeParams: List[Symbol] = Nil
  final class TypeMemberSymbol(s: ts.TypeSymbolWithBounds, m: Mirror) extends TypeSymbol(s, m):
    def name = TypeName(encoded(plainName(s)))
    override def isAliasType = s.declaredBounds.isInstanceOf[tt.TypeAlias]
    override def isAbstractType = !isAliasType
    override def isAbstract = isAbstractType
    def typeSignature = s.declaredBounds match { case tt.TypeAlias(a) => Type(a, m); case b => new TypeBounds(b, m) }
    def toType = Type(s.localRef, m)
  /** The symbol behind a wildcard or a type parameter without a tag. It has bounds but no declaration. */
  final class BoundSymbol(n: String, bounds: tt.TypeBounds, private[reflect] val id: AnyRef, m: Mirror, override val isExistential: Boolean) extends TypeSymbol(null, m):
    def name = TypeName(n)
    override def fullName = n
    override def isAbstract = true
    override def isAbstractType = true
    override def owner = NoSymbol
    override def isStatic = false
    def typeSignature = new TypeBounds(bounds, m)
    def toType: Type = new BoundRef(this, bounds, m)
    override def equals(o: Any) = o match { case b: BoundSymbol => b.id eq id; case _ => false }
    override def hashCode = System.identityHashCode(id)
  sealed class ClassSymbol(private[reflect] val cls: ts.ClassSymbol, m: Mirror) extends TypeSymbol(cls, m):
    def name = TypeName(encoded(plainName(cls)))
    override def typeParams = cls.typeParams.map(wrap(_, m))
    override def isClass = true
    override def isModuleClass = cls.isModuleClass
    def isTrait = cls.isTrait
    def isCaseClass = cls.isCaseClass
    def isDerivedValueClass = !cls.isTrait && query { val v = summon[tc.Context].defn.AnyValClass; cls != v && cls.parentClasses.contains(v) } && !Binary.isPrimitive(cls)
    def isSealed = cls.openLevel == tastyquery.Modifiers.OpenLevel.Sealed
    override def isAbstract = cls.isAbstractClass || cls.isTrait
    override def isJavaEnum = cls.sourceLanguage == tastyquery.SourceLanguage.Java && query(cls.parentClasses).exists(_.name.toString == "Enum")
    override def isFinal = !cls.isModuleClass && cls.openLevel == tastyquery.Modifiers.OpenLevel.Final
    def module: Symbol = query(cls.moduleValue.fold(NoSymbol)(new ModuleSymbol(_, m)))
    override def companion: Symbol =
      query(cls.companionClass).fold(NoSymbol)(c => if c.isModuleClass then new ClassSymbol(c, m).module else new ClassSymbol(c, m))
    def toType: Type = Type(if cls.typeParams.isEmpty then cls.localRef else cls.appliedRefInsideThis, m)
    def typeSignature: Type = { val i = new ClassInfoType(cls, m); if cls.typeParams.isEmpty then i else new PolyType(typeParams, i) }
    def selfType: Type = Type(cls.selfType, m)
    // Pickles do not say which constructor is primary: it is the one whose parameters are the class's parameter fields.
    def primaryConstructor: Symbol =
      def params(c: MethodSymbol) = c.paramLists.flatten.map(_.name.toString.trim)
      val fields = query(cls.declarations).collect { case t: ts.TermSymbol if t.isParamAccessor => t.name.toString }.toSet
      val cs = constructors
      cs.find(c => params(c).toSet == fields).orElse(cs.headOption).getOrElse(NoSymbol)
    private[reflect] def constructors: List[MethodSymbol] = declared(cls, m).collect { case c: MethodSymbol if c.isConstructor => c }
    def baseClasses: List[Symbol] = query(cls.linearization).filterNot(_.name.toString == "Matchable").map(new ClassSymbol(_, m))
    def knownDirectSubclasses: Set[Symbol] = query(cls.sealedChildren).map {
      case c: ts.ClassSymbol => new ClassSymbol(c, m)
      case t: ts.TermSymbol => query(t.moduleClass).fold(wrap(t, m))(new ClassSymbol(_, m))
      case o => wrap(o, m)
    }.toSet

  /** The nameless class that scala-reflect gives a refinement or an intersection. */
  final class RefinementClass(private[reflect] val refined: RefinedType, c: ts.ClassSymbol, m: Mirror) extends ClassSymbol(c, m):
    override def name = TypeName("<refinement>")
    override def fullName = "<refinement>"
    override def owner = NoSymbol
    override def isTrait = false
    override def isCaseClass = false
    override def isSealed = false
    override def isFinal = false
    override def isAbstract = false
    override def isModuleClass = false
    override def isJavaEnum = false
    override def isStatic = false
    override def companion = NoSymbol
    override def annotations = Nil
    override def typeParams = Nil
    override def typeSignature = refined
    override def toType = refined
    override def baseClasses = this :: refined.parents.foldLeft(List.empty[Symbol])((acc, p) => p.baseClasses.filterNot(acc.contains) ++ acc)
    override def equals(o: Any) = o match { case r: RefinementClass => r.refined == refined; case _ => false }
    override def hashCode = refined.hashCode

  sealed class TermSymbol(private[reflect] val term: ts.TermSymbol, m: Mirror, r: Role) extends Symbol(term, m, r):
    override def isTerm = true
    def isVal = role == Role.Field && term.kind == TermSymbolKind.Val
    def isVar = role == Role.Field && term.kind == TermSymbolKind.Var
    def isLazy = term.kind == TermSymbolKind.LazyVal
    def isParamWithDefault: Boolean = term.isParamWithDefault || term.name.isInstanceOf[tn.DefaultGetterName]
    def isGetter = role == Role.Getter
    def getter: Symbol = Members.sameRole(term, mirror, Role.Getter).getOrElse(NoSymbol)
    // scala-reflect ends a field's name with a space when it also has a getter.
    def name: Name = TermName(encoded(plainName(term)) + (if role == Role.Field && Members.hasGetter(term) then " " else ""))
    def isParamAccessor = term.isParamAccessor
    def typeSignature: Type = signature(term.declaredType, None)
    override def typeSignatureIn(site: Type): Type = site.prefix.fold(typeSignature)(p => signature(query(term.typeAsSeenFrom(p)), Some(site)))
    private def signature(t: tt.TypeOrMethodic, site: Option[Type]): Type =
      if role == Role.Getter then NullaryMethodType(Type(t, m))
      else if !term.isMethod then Type(t, m)
      else (t, term.paramSymss) match
        // A constructor has its own copy of the class's type parameters.
        case (p: tt.PolyType, Right(_) :: rest) if term.name == tn.nme.Constructor =>
          val c = term.owner.asClass
          val args = site.flatMap(_.proper).flatMap(x => query(x.baseType(c))).collect { case a: tt.AppliedType => a.args }.getOrElse(query(c.typeParams).map(_.localRef))
          methodic(query(p.instantiate(args)), rest, m)
        case (t, clauses) => methodic(t, clauses, m)
    override def overrides: List[Symbol] = query(term.allOverriddenSymbols.toList).collect { case t: ts.TermSymbol => Members.sameRole(t, m, role) }.flatten
  /** A class that neither TASTy nor a pickle describes: anonymous, local, or made by the compiler, such as Tuple2$mcII$sp.
    * Its place in the hierarchy is known, but not its members. */
  final class BytecodeClass(private[reflect] val binary: Class[?], m: Mirror) extends ClassSymbol(BytecodeClass.parents(binary, m).head.cls, m):
    private lazy val supers = BytecodeClass.parents(binary, m)
    private def parents = query(supers)
    override def name = TypeName(binary.getName.substring(binary.getName.lastIndexOf('.') + 1))
    override def fullName = binary.getName
    override def owner = NoSymbol
    override def isTrait = binary.isInterface
    override def isCaseClass = false
    override def isSealed = false
    override def isDerivedValueClass = false
    override def isFinal = Modifier.isFinal(binary.getModifiers)
    override def isAbstract = Modifier.isAbstract(binary.getModifiers)
    override def isModuleClass = false
    override def isJavaEnum = false
    override def isStatic = false
    override def isPublic = Modifier.isPublic(binary.getModifiers)
    override def companion = NoSymbol
    override def annotations = Nil
    override def typeParams = Nil
    override def knownDirectSubclasses = Set.empty
    override def primaryConstructor = NoSymbol
    override def toType: Type = new BytecodeType(this, parents.map(_.toType.proper.get).reduce(tt.AndType(_, _)), m)
    override def typeSignature = toType
    override def baseClasses = this :: parents.foldLeft(List.empty[Symbol])((acc, p) => p.baseClasses.filterNot(acc.contains) ++ acc)
    override def equals(o: Any) = o match { case b: BytecodeClass => b.binary == binary; case _ => false }
    override def hashCode = binary.hashCode
  private object BytecodeClass:
    def parents(c: Class[?], m: Mirror): List[ClassSymbol] =
      (Option(c.getSuperclass).getOrElse(classOf[Object]) :: c.getInterfaces.toList).map(m.classSymbol)

  /** Several members with one name, as `decl` and `member` return them. */
  final class OverloadedSymbol(override val alternatives: List[TermSymbol], m: Mirror) extends TermSymbol(alternatives.head.term, m, alternatives.head.role):
    override def isOverloaded = true
    override def isGetter = false
    override def asMethod = throw ScalaReflectionException(s"value $name encapsulates multiple overloaded alternatives and cannot be treated as a method. Consider invoking `<offending symbol>.asTerm.alternatives` and manually picking the required method")
    override def typeSignature = NoType
    override def equals(o: Any) = o match { case s: OverloadedSymbol => s.alternatives == alternatives; case _ => false }
  final class ParamSymbol(p: ts.TermSymbol, n: String, t: Type, m: Mirror) extends TermSymbol(p, m, Role.Plain):
    override def name = TermName(encoded(n))
    override def typeSignature = t
    override def typeSignatureIn(site: Type) = t
    override def fullName = if p == null then n else super.fullName
    override def owner = if p == null then NoSymbol else super.owner
    override def equals(o: Any) = if p == null then o.asInstanceOf[AnyRef] eq this else super.equals(o)
  /** A member that exists only in a refinement. */
  final class RefinementMember(r: tt.TermRefinement, m: Mirror) extends MethodSymbol(null, m, Role.Plain):
    override def name = TermName(encoded(r.refinedName.toString))
    override def fullName = "<refinement>." + name
    override def owner = NoSymbol
    override def isStatic = false
    override def isAbstract = true
    override def isConstructor = false
    override def isCaseAccessor = false
    override def isParamAccessor = false
    override def isLazy = false
    override def isParamWithDefault = false
    override def overrides = Nil
    override def typeSignature = methodic(r.refinedType, Nil, m)
    override def typeSignatureIn(site: Type) = typeSignature
    override def equals(o: Any) = o.asInstanceOf[AnyRef] eq this
  sealed class MethodSymbol(t: ts.TermSymbol, m: Mirror, r: Role) extends TermSymbol(t, m, r):
    override def isMethod = true
    override def isConstructor = t.name == tn.nme.Constructor
    def isPrimaryConstructor = isConstructor && owner.asClass.primaryConstructor == this
    def isCaseAccessor = t.isCaseClassAccessor
    def paramLists: List[List[Symbol]] = typeSignature.paramLists
    def typeParams: List[Symbol] = typeSignature match { case p: PolyType => p.typeParams; case _ => Nil }
    def returnType: Type = typeSignature.finalResultType
  final class ModuleSymbol(t: ts.TermSymbol, m: Mirror) extends TermSymbol(t, m, Role.Plain):
    override def isModule = true
    def moduleClass: Symbol = query(t.moduleClass).fold(NoSymbol)(new ClassSymbol(_, m))
    override def companion: Symbol = moduleClass.companion
    override def typeSignature: Type = moduleClass.asClass.toType
    override def typeSignatureIn(site: Type): Type = typeSignature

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
    def name = TermName(encoded(p.name.toString)); def typeSignature = NoType
    override def owner: Symbol = if p.isRootPackage then NoSymbol else new PackageSymbol(p.owner.nn, m)

  private object Members:
    private def inClass(t: ts.TermSymbol) = t.owner.isClass
    def isJava(t: ts.TermSymbol) = t.sourceLanguage == tastyquery.SourceLanguage.Java
    // private[this] needs no getter, except where the value is computed on demand or stored in another class.
    def hasGetter(t: ts.TermSymbol): Boolean = inClass(t) && !t.isMethod && !isJava(t) && (!privateThis(t) || t.kind == TermSymbolKind.LazyVal || t.owner.asClass.isTrait)
    def privateThis(t: ts.TermSymbol): Boolean = t.visibility == tastyquery.Modifiers.Visibility.PrivateThis
    def hasField(t: ts.TermSymbol)(using tc.Context): Boolean =
      !t.isMethod && t.kind != TermSymbolKind.LazyVal && !t.isAbstractMember && !t.owner.asClass.isTrait
    def views(t: ts.TermSymbol, m: Mirror): List[TermSymbol] =
      def field = m.query(hasField(t))
      if t.isModuleVal then List(new ModuleSymbol(t, m))
      else if t.isMethod then List(new MethodSymbol(t, m, Role.Plain))
      else if !inClass(t) then List(new TermSymbol(t, m, Role.Plain))
      else if isJava(t) then List(new TermSymbol(t, m, Role.Field))
      else (if hasGetter(t) then List(new MethodSymbol(t, m, Role.Getter)) else Nil) ++ (if field then List(new TermSymbol(t, m, Role.Field)) else Nil)
    def sameRole(t: ts.TermSymbol, m: Mirror, r: Role): Option[TermSymbol] = views(t, m).find(v => v.role == r || r != Role.Field && v.isMethod)
  // tasty-query keeps declarations in a hash map, so source order comes from the tree. Pickles have no tree.
  private def inOrder(c: ts.ClassSymbol)(using tc.Context): List[ts.TermOrTypeSymbol] =
    def start(s: ts.Symbol): Int = s.tree.fold(Int.MaxValue)(t => if t.pos.isUnknown then Int.MaxValue else t.pos.pointOffset)
    c.declarations.sortBy(start)
  private def declared(c: ts.ClassSymbol, m: Mirror): List[Symbol] =
    m.query(inOrder(c)).flatMap {
      case t: ts.TermSymbol if c.isTrait && !Members.isJava(t) && t.name == tn.nme.Constructor => Nil
      case t: ts.TermSymbol => Members.views(t, m)
      case p: ts.ClassTypeParamSymbol => Nil
      case o: ts.ClassSymbol if o.isModuleClass => Nil // its module stands for it
      case s => List(wrap(s, m))
    }
  private def allMembers(c: ts.ClassSymbol, m: Mirror): List[Symbol] = m.query:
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
  type TypeRefApi = TypeRef; type RefinedTypeApi = RefinedType; type ExistentialTypeApi = ExistentialType; type ConstantTypeApi = ConstantType
  type NullaryMethodTypeApi = NullaryMethodType; type MethodSymbolApi = MethodSymbol
  /** Never made: annotations on types are dropped. */
  sealed abstract class AnnotatedType extends Type(NoType.tpe, defaultMirror) { def annotations: List[Annotation] }
  type AnnotatedTypeApi = AnnotatedType
  sealed class Type private[reflect] (private[reflect] val tpe: tt.TypeOrMethodic, private[reflect] val mirror: Mirror):
    protected def query[A](body: tc.Context ?=> A): A = mirror.query(body)
    private[reflect] def proper: Option[tt.Type] = tpe match { case t: tt.Type => Some(t); case _ => None }
    private[reflect] def prefix: Option[tt.Prefix] = proper
    /** This type as an argument of another. */
    private[reflect] def asArg: tt.TypeOrWildcard = proper.getOrElse(throw ScalaReflectionException(s"$this is not a type argument"))
    /** Applies f to every part of this type, innermost first. */
    def map(f: Type => Type): Type = f(mapOver(f))
    private[reflect] def mapOver(f: Type => Type): Type =
      def in(t: tt.Type): tt.Type = Type(t, mirror).map(f).proper.getOrElse(t)
      def bounds(b: tt.TypeBounds): tt.TypeBounds = b match
        case tt.TypeAlias(a) => tt.TypeAlias(in(a))
        case b => tt.AbstractTypeBounds(in(b.low), in(b.high))
      def head(t: tt.Type): tt.Type = t match
        case r: tt.TypeRef => (r.prefix, query(r.optSymbol)) match
          case (p: tt.Type, Some(s)) => tt.TypeRef(in(p), s)
          case _ => r
        case t => t
      proper.fold(this) {
        case a: tt.AppliedType =>
          val (tycon, args) = (head(a.tycon), a.args.map { case w: tt.WildcardTypeArg => tt.WildcardTypeArg(bounds(w.bounds)); case t: tt.Type => in(t) })
          Type(query(tycon.appliedTo(args)), mirror)
        case a: tt.AndType => Type(tt.AndType(in(a.first), in(a.second)), mirror)
        case r: tt.TypeRefinement => Type(tt.TypeRefinement(in(r.parent), r.refinedName, bounds(r.refinedBounds)), mirror)
        case r: tt.TermRefinement => Type(tt.TermRefinement(in(r.parent), r.isStable, r.refinedName, r.refinedType match { case t: tt.Type => in(t); case o => o }), mirror)
        case t => Type(head(t), mirror)
      }
    private def mapped(f: tc.Context ?=> tt.Type => tt.Type): Type = proper.fold(this)(t => Type(query(f(t)), mirror))
    def exists(p: Type => Boolean): Boolean = { var r = false; map { t => r ||= p(t); t }; r }
    def contains(s: Symbol): Boolean = exists(_.typeSymbol == s)
    def dealias: Type = mapped(_.dealias)
    def widen: Type = mapped { case s: tt.SingletonType => s.underlying; case t => t }
    def asSeenFrom(pre: Type, owner: Symbol): Type = pre.prefix.fold(this)(p => mapped(_.asSeenFrom(p, owner.sym)))
    /** As in scala.reflect.internal: a value's type, or the type under a wildcard's quantifier. Any other type is its own. */
    def underlying: Type = this
    def typeConstructor: Type = proper match { case Some(a: tt.AppliedType) => Type(a.tycon, mirror); case _ => this }
    def typeParams: List[Symbol] = proper match { case Some(r: tt.TypeRef) => cls.fold(Nil)(_.typeParams.map(wrap(_, mirror))); case _ => Nil }
    def takesTypeArgs: Boolean = typeParams.nonEmpty
    def <:<(o: Type): Boolean = (proper, o.proper) match
      case (Some(a), Some(b)) => query(a.isSubType(b))
      case _ => false
    def =:=(o: Type): Boolean = (proper, o.proper) match
      case (Some(a), Some(b)) => query(a.isSameType(b))
      case _ => false
    // scala-reflect shares equal types, and code uses them as map keys.
    private lazy val ownKey: Any = query(Key.of(tpe))
    private[reflect] def key: Any = query(ownKey)
    override def equals(o: Any): Boolean = o match { case t: Type => (t eq this) || t.getClass == getClass && t.key == key; case _ => false }
    override def hashCode: Int = key.hashCode
    def typeSymbol: Symbol = proper.fold(NoSymbol)(t => symOf(t))
    private def symOf(t: tt.Type): Symbol = query(t.dealias match
      case _: tt.NothingType => summon[tc.Context].defn.SyntacticNothingType.optSymbol.fold(NoSymbol)(wrap(_, mirror))
      case r: tt.TypeRef => r.optSymbol.fold(NoSymbol)(wrap(_, mirror))
      case a: tt.AppliedType => symOf(a.tycon)
      case r: (tt.AndType | tt.RefinedOrRecType) => new RefinedType(r, mirror).typeSymbol
      case p: tt.TypeProxy => symOf(p.underlying)
      case x => classOfType(x).fold(NoSymbol)(new ClassSymbol(_, mirror)))
    def termSymbol: Symbol = proper match
      case Some(r: tt.TermRef) => query(r.optSymbol).fold(NoSymbol)(wrap(_, mirror))
      case _ => NoSymbol
    def typeArgs: List[Type] = proper match
      case Some(a: tt.AppliedType) => argsOf(a)
      case _ => Nil
    private[reflect] def argsOf(a: tt.AppliedType): List[Type] = a.args.zipWithIndex.map {
      case (w: tt.WildcardTypeArg, i) => new BoundSymbol("_$" + (i + 1), w.bounds, w, mirror, true).toType
      case (t: tt.Type, _) => Type(t, mirror)
    }
    def finalResultType: Type = this
    def resultType: Type = this
    def paramLists: List[List[Symbol]] = Nil
    private[reflect] def cls: Option[ts.ClassSymbol] = proper.flatMap(t => query(classOfType(t)))
    def baseClasses: List[Symbol] = typeSymbol match
      case r: RefinementClass => r.baseClasses
      case n if n != NoSymbol && cls.isEmpty => List(n, definitions.AnyClass) // Nothing
      case _ => cls.fold(Nil)(new ClassSymbol(_, mirror).baseClasses)
    def baseType(s: Symbol): Type = (proper, s.sym) match
      case (Some(t), c: ts.ClassSymbol) => query(t.baseType(c)).fold(NoType)(Type(_, mirror))
      case _ => NoType
    def members: MemberScope = new MemberScope(cls.fold(Nil)(allMembers(_, mirror)), true)
    def decls: MemberScope = new MemberScope(cls.fold(Nil)(declared(_, mirror)), false)
    def member(n: Name): Symbol = named(members, n)
    def decl(n: Name): Symbol = named(decls, n)
    private def named(ss: MemberScope, n: Name): Symbol = ss.toList.filter(_.name == n) match
      case Nil => NoSymbol
      case List(s) => s
      case many => many.collect { case t: TermSymbol => t } match { case Nil => many.head; case ts => new OverloadedSymbol(ts, mirror) }
    def companion: Type = cls.flatMap(c => query(c.companionClass)).fold(NoType)(new ClassSymbol(_, mirror).toType)
    private[reflect] def arrayElement: Option[Type] = proper.map(t => query(t.dealias)) match
      case Some(a: tt.AppliedType) if cls.contains(defn(_.ArrayClass)) => a.args.head match
        case w: tt.WildcardTypeArg => Some(Type(w.bounds.high, mirror))
        case e: tt.Type => Some(Type(e, mirror))
      case _ => None
    private def defn[A](f: tc.Context ?=> tastyquery.Definitions => A): A = query(f(summon[tc.Context].defn))
    def erasure: Type = typeSymbol match
      case c: ClassSymbol if c.isDerivedValueClass =>
        query(c.cls.declarations).collectFirst { case t: ts.TermSymbol if t.isParamAccessor => new TermSymbol(t, mirror, Role.Field).typeSignatureIn(this).erasure }.getOrElse(boxedErasure)
      case _ => boxedErasure
    /** The erasure of a value class inside an array is the class itself. */
    private def boxedErasure: Type = arrayElement.flatMap(_.boxedErasure.proper) match
      case Some(e) => Type(defn(_.ArrayTypeOf(e)), mirror)
      case None => proper.map(t => Type(query(t.dealias), mirror)) match
        case Some(r: RefinedType) => r.dominator.erasure
        case _ if cls.exists(c => c == defn(_.AnyClass) || c == defn(_.AnyValClass)) => Type(defn(_.ObjectClass).localRef, mirror)
        case _ if cls.exists(c => c.owner == defn(_.scalaPackage) && plainName(c) == "Unit") => mirror.staticClass("scala.runtime.BoxedUnit").toType
        case _ => cls.fold(this)(c => Type(c.localRef, mirror))
    override def toString: String = Show.tpe(tpe)
  object Type:
    private[reflect] def apply(t: tt.TypeOrMethodic, m: Mirror): Type = m.query:
      t match
        case r: tt.RepeatedType => apply(summon[tc.Context].findStaticClass("scala.collection.immutable.Seq").staticRef.appliedTo(r.elemType), m)
        case b: tt.ByNameType => apply(b.underlying, m)
        case a: tt.AnnotatedType => apply(a.typ, m)
        case f: tt.FlexibleType => apply(f.nonNullableType, m)
        case a: tt.AppliedType if isAndOr(a.tycon) => apply(a.dealias, m)
        case a: tt.AppliedType if a.args.exists(_.isInstanceOf[tt.WildcardTypeArg]) => new ExistentialType(a, m)
        case r: (tt.TypeRef | tt.AppliedType | tt.NothingType) => new TypeRef(r, m)
        case r: tt.TermRef => new SingleType(r, m)
        case r: tt.ThisType => new ThisType(r, r.tref.optSymbol.fold(NoSymbol)(wrap(_, m)), m)
        case c: tt.ConstantType => new ConstantType(c, m)
        case r: (tt.AndType | tt.RefinedOrRecType) => new RefinedType(r, m)
        case o: tt.Type => new Type(o, m)
        case o => methodic(o, Nil, m)
    // TASTy writes A & B, and Scala 2's A with B, as an application of a type named &.
    private def isAndOr(t: tt.Type) = t match
      case r: tt.TypeRef => (r.name.toString == "&" || r.name.toString == "|") && r.prefix.isInstanceOf[tt.PackageRef]
      case _ => false
  private object Key:
    def of(t: Any)(using tc.Context): Any = t match
      case r: tt.TypeRef => named(r.optSymbol, r.name, r.prefix)
      case r: tt.TermRef => named(r.optSymbol, r.name, r.prefix)
      case t: tt.ThisType => ("this", of(t.tref))
      case a: tt.AppliedType => of(a.tycon) :: a.args.map(of)
      case a: tt.AndType => ("and", of(a.first), of(a.second))
      case w: tt.WildcardTypeArg => of(w.bounds)
      case b: tt.TypeBounds => ("bounds", of(b.low), of(b.high))
      case r: tt.TypeRefinement => (of(r.parent), r.refinedName, of(r.refinedBounds))
      case r: tt.TermRefinement => (of(r.parent), r.refinedName, of(r.refinedType))
      case m: tt.MethodType => (m.paramTypes.map(of), of(m.resultType))
      case c: tt.ConstantType => ("constant", c.value.value)
      case _: tt.NothingType => "Nothing"
      case o => o
    private def named(s: Option[ts.Symbol], n: tn.Name, p: tt.Prefix)(using tc.Context): Any = s match
      case Some(s) => if staticOwner(s.owner) then s else (s, of(p))
      case None => (n, of(p))

  sealed trait Scope extends scala.collection.Iterable[Symbol]
  final class MemberScope private[reflect] (syms: List[Symbol], inherited: Boolean) extends scala.collection.AbstractIterable[Symbol], Scope:
    def iterator: Iterator[Symbol] = syms.iterator
    override def toList: List[Symbol] = syms
    /** Declaration order within each class. */
    def sorted: List[Symbol] = if !inherited then syms else
      val byOwner = syms.groupBy(_.owner)
      syms.map(_.owner).distinct.flatMap(byOwner(_).reverse)

  object NoType extends Type(defaultMirror.nothing, defaultMirror)
  object NoPrefix extends Type(defaultMirror.nothing, defaultMirror) { override private[reflect] def proper = None }
  sealed class TypeRef private[reflect] (t: tt.Type, m: Mirror) extends Type(t, m):
    private def head = t match { case a: tt.AppliedType => a.tycon; case o => o }
    def pre: Type = head match
      case r: tt.TypeRef => prefixType(r.prefix, m)
      case _ => NoPrefix
    /** Unlike typeSymbol, this is the alias if the type names one. */
    def sym: Symbol = head match
      case r: tt.TypeRef => query(r.optSymbol).fold(NoSymbol)(wrap(_, m))
      case _ => typeSymbol
    def args: List[Type] = typeArgs
    // The type under a quantifier refers to the quantified symbols, so it stays a TypeRef.
    override def dealias: Type = (t, query(t.dealias)) match
      case (a: tt.AppliedType, d: tt.AppliedType) if a.args.exists(_.isInstanceOf[tt.WildcardTypeArg]) => new TypeRef(d, m)
      case (_, d) => Type(d, m)
  object TypeRef { def unapply(t: TypeRef): Some[(Type, Symbol, List[Type])] = Some((t.pre, t.sym, t.typeArgs)) }
  /** A reference to a wildcard, or to a type parameter without a tag. */
  final class BoundRef private[reflect] (s: BoundSymbol, bounds: tt.TypeBounds, m: Mirror) extends TypeRef(bounds.high, m):
    override def pre = NoPrefix
    override def sym = s
    override def typeSymbol = s
    override def typeArgs = Nil
    override def dealias = this
    override private[reflect] def mapOver(f: Type => Type) = this
    override private[reflect] def asArg = s.id match { case w: tt.WildcardTypeArg => w; case _ => super.asArg }
    override private[reflect] def key = s
    override def toString = s.name.toString
  final class BytecodeType private[reflect] (c: BytecodeClass, parents: tt.Type, m: Mirror) extends TypeRef(parents, m):
    private def unknown = throw ScalaReflectionException(s"${c.fullName} has no Scala signature, so its members are not known")
    override def pre = NoPrefix
    override def sym = c
    override def typeSymbol = c
    override def typeArgs = Nil
    override def dealias = this
    override def erasure = this
    override def members = unknown
    override def decls = unknown
    override private[reflect] def mapOver(f: Type => Type) = this
    override private[reflect] def key = c
    override def toString = c.fullName
  private def prefixType(p: tt.Prefix, m: Mirror): Type = p match
    case t: tt.Type => Type(t, m)
    case p: tt.PackageRef => new ThisType(m.nothing, new PackageSymbol(p.symbol, m), m)
    case _ => NoPrefix
  final class SingleType private[reflect] (t: tt.TermRef, m: Mirror) extends Type(t, m):
    def pre: Type = prefixType(t.prefix, m)
    def sym: Symbol = termSymbol
    override def underlying: Type = Type(query(t.underlying), m)
  object SingleType { def unapply(t: SingleType): Some[(Type, Symbol)] = Some((t.pre, t.sym)) }
  final class ThisType private[reflect] (t: tt.Type, val sym: Symbol, m: Mirror) extends Type(t, m):
    override private[reflect] def proper = if sym.isClass then super.proper else None
    override private[reflect] def key = sym
    override def underlying: Type = t match { case t: tt.ThisType => Type(query(t.underlying), m); case _ => this }
    override def toString = if sym.isClass then super.toString else sym.fullName
  object ThisType { def unapply(t: ThisType): Some[Symbol] = Some(t.sym) }
  final class ConstantType private[reflect] (t: tt.ConstantType, m: Mirror) extends Type(t, m):
    def value: Constant = Constant(t.value.value)
    override def underlying: Type = Type(query(t.underlying), m)
  object ConstantType { def unapply(t: ConstantType): Some[Constant] = Some(t.value) }
  /** `C[_]`: its underlying type is C applied to the quantified symbols. */
  final class ExistentialType private[reflect] (t: tt.AppliedType, m: Mirror) extends Type(t, m):
    def quantified: List[Symbol] = argsOf(t).collect { case b: BoundRef => b.sym }
    // The underlying type's arguments are the quantified symbols; these are free of them.
    override def typeArgs: List[Type] = t.args.map { case w: tt.WildcardTypeArg => Type(w.bounds.high, m); case a: tt.Type => Type(a, m) }
    override def underlying: Type = new TypeRef(t, m)
  object ExistentialType { def unapply(t: ExistentialType): Some[(List[Symbol], Type)] = Some((t.quantified, t.underlying)) }
  final class RefinedType private[reflect] (t: tt.AndType | tt.RefinedOrRecType, m: Mirror) extends Type(t, m):
    private lazy val parts: (List[tt.Type], List[Symbol]) =
      def go(t: tt.Type): (List[tt.Type], List[Symbol]) = t match
        case a: tt.AndType => { val (p, d) = go(a.first); val (q, e) = go(a.second); (p ++ q, d ++ e) }
        case r: tt.TermRefinement => { val (p, d) = go(r.parent); (p, d :+ new RefinementMember(r, m)) }
        case r: tt.TypeRefinement => { val (p, d) = go(r.parent); (p, d :+ new BoundSymbol(r.refinedName.toString, r.refinedBounds, r, m, false)) }
        case r: tt.RecType => go(r.parent)
        case o => (List(o), Nil)
      go(t)
    private lazy val parentTypes = parts._1.map(Type(_, m))
    def parents: List[Type] = query(parentTypes)
    override def decls: MemberScope = new MemberScope(parts._2, false)
    override def members: MemberScope = new MemberScope((parts._2 ++ parents.flatMap(_.members.toList)).distinct, true)
    override def typeSymbol: Symbol = cls.fold(NoSymbol)(new RefinementClass(this, _, m))
    /** The parent that Scala 2 erases the type to. */
    private[reflect] def dominator: Type =
      val cs = parents.map(_.typeSymbol)
      val own = parents.filter(p => !cs.exists(c => c != p.typeSymbol && c.isClass && c.asClass.baseClasses.contains(p.typeSymbol)))
      own.find(p => p.typeSymbol.isClass && !p.typeSymbol.asClass.isTrait).getOrElse(own.head)
  object RefinedType { def unapply(t: RefinedType): Some[(List[Type], MemberScope)] = Some((t.parents, t.decls)) }
  final class TypeBounds private[reflect] (b: tt.TypeBounds, m: Mirror) extends Type(b.high, m):
    def lo: Type = Type(b.low, m); def hi: Type = Type(b.high, m)
    override private[reflect] def asArg = tt.WildcardTypeArg(b)
    override private[reflect] def key = query(Key.of(b))
  object TypeBounds { def unapply(t: TypeBounds): Some[(Type, Type)] = Some((t.lo, t.hi)) }
  /** Exists only during type inference, so runtime code can name it but never meets one. */
  final class BoundedWildcardType private (val bounds: TypeBounds) extends Type(bounds.tpe, bounds.mirror)
  object BoundedWildcardType { def unapply(t: BoundedWildcardType): Some[TypeBounds] = Some(t.bounds) }

  /** The declared shape of a class, as opposed to a reference to it. */
  sealed trait ClassInfoTypeApi { def parents: List[Type]; def decls: MemberScope }
  final class ClassInfoType(c: ts.ClassSymbol, m: Mirror) extends Type(c.localRef, m), ClassInfoTypeApi:
    override private[reflect] def prefix = Some(c.thisType)
    override private[reflect] def cls = Some(c)
    def parents = query(c.parents).map(Type(_, m))
  object ClassInfoType { def unapply(t: ClassInfoType): Some[(List[Type], MemberScope, Symbol)] = Some((t.parents, t.decls, t.typeSymbol)) }
  final class NullaryMethodType private (override val resultType: Type) extends Type(resultType.tpe, resultType.mirror):
    override def finalResultType = resultType.finalResultType
    override def typeSymbol = resultType.typeSymbol
    override def typeArgs = Nil
    override private[reflect] def mapOver(f: Type => Type) = NullaryMethodType(resultType.map(f))
    override def toString = resultType.toString
  object NullaryMethodType:
    def apply(t: Type): NullaryMethodType = new NullaryMethodType(t)
    def unapply(t: NullaryMethodType): Some[Type] = Some(t.resultType)
  final class MethodType private[reflect] (t: tt.MethodType, val params: List[Symbol], override val resultType: Type) extends Type(t, resultType.mirror):
    override def paramLists = params :: resultType.paramLists
    override def finalResultType = resultType.finalResultType
    override def typeSymbol = resultType.typeSymbol
    override def toString = params.map(p => s"${p.name}: ${p.typeSignature}").mkString("(", ", ", ")") + resultType
  object MethodType { def unapply(t: MethodType): Some[(List[Symbol], Type)] = Some((t.params, t.resultType)) }
  final class PolyType private[reflect] (override val typeParams: List[Symbol], override val resultType: Type) extends Type(resultType.tpe, resultType.mirror):
    override private[reflect] def prefix = resultType.prefix
    override private[reflect] def cls = resultType.cls
    override def paramLists = resultType.paramLists
    override def finalResultType = resultType.finalResultType
    override def typeSymbol = resultType.typeSymbol
    override def typeArgs = Nil
    override def toString = typeParams.map(_.name).mkString("[", ",", "]") + resultType
  object PolyType { def unapply(t: PolyType): Some[(List[Symbol], Type)] = Some((t.typeParams, t.resultType)) }
  /** A method's type, with the method's own symbols for its parameters where it has them. */
  private[reflect] def methodic(t: tt.TypeOrMethodic, clauses: List[ts.ParamSymbolsClause], m: Mirror, nullary: Boolean = true): Type = m.query:
    t match
      case t: tt.MethodType =>
        val (syms, rest) = clauses match { case Left(ps) :: r => (ps, r); case _ => (Nil, Nil) }
        val ps = t.paramNames.zip(t.paramTypes).zipWithIndex.map { case ((n, p), i) => new ParamSymbol(syms.lift(i).orNull, n.toString, Type(p, m), m) }
        new MethodType(t, ps, methodic(if syms.isEmpty then t.resultType else t.instantiate(syms.map(_.localRef)), rest, m, false))
      case t: tt.PolyType => clauses match
        case Right(tps) :: r => new PolyType(tps.map(wrap(_, m)), methodic(t.instantiate(tps.map(_.localRef)), r, m))
        case _ => methodic(t.instantiate(t.paramTypeBounds.map(_.high)), Nil, m)
      case t: tt.Type => if nullary then NullaryMethodType(Type(t, m)) else Type(t, m)
      case o => new Type(o, m)

  def appliedType(tycon: Type, args: List[Type]): Type = if args.isEmpty then tycon else
    tycon.typeConstructor.proper match
      case Some(t) if tycon.typeSymbol != definitions.AnyClass && !t.isInstanceOf[tt.NothingType] => Type(tycon.mirror.query(t.appliedTo(args.map(_.asArg))), tycon.mirror)
      case _ => tycon
  def appliedType(tycon: Type, args: Type*)(using DummyImplicit): Type = appliedType(tycon, args.toList)
  def appliedType(sym: Symbol, args: List[Type]): Type = appliedType(sym.asType.toType, args)
  def appliedType(sym: Symbol, args: Type*): Type = appliedType(sym.asType.toType, args.toList)
  object internal:
    def refinedType(parents: List[Type], owner: Symbol): Type =
      val m = parents.head.mirror
      Type(m.query(parents.map(_.asArg).collect { case t: tt.Type => t }.reduceLeft(tt.AndType(_, _))), m)
    def thisType(sym: Symbol): Type = new ThisType(sym.mirror.nothing, sym, sym.mirror)
    def singleType(pre: Type, sym: Symbol): Type =
      val term = sym.sym.asTerm
      Type(sym.mirror.query(if sym.isStatic then term.staticRef else tt.TermRef(pre.proper.get, term)), sym.mirror)
    def typeRef(pre: Type, sym: Symbol, args: List[Type]): Type = pre.proper match
      case Some(p) => appliedType(Type(pre.mirror.query(tt.TypeRef(p, sym.sym.asInstanceOf[ts.TypeSymbol])), pre.mirror), args)
      case None => appliedType(sym, args)
  object definitions:
    private def d[A](f: tc.Context ?=> tastyquery.Definitions => A): A = defaultMirror.query(f(summon[tc.Context].defn))
    lazy val AnyClass: ClassSymbol = new ClassSymbol(d(_.AnyClass), defaultMirror)
    lazy val AnyRefClass: ClassSymbol = new ClassSymbol(d(_.ObjectClass), defaultMirror)
    lazy val AnyValClass: ClassSymbol = new ClassSymbol(d(_.AnyValClass), defaultMirror)
    def ObjectClass: ClassSymbol = AnyRefClass
    private def cls(n: String) = defaultMirror.staticClass("scala." + n)
    lazy val StringClass: ClassSymbol = defaultMirror.staticClass("java.lang.String")
    lazy val ArrayClass: ClassSymbol = cls("Array"); lazy val OptionClass: ClassSymbol = cls("Option"); lazy val UnitClass: ClassSymbol = cls("Unit")
    lazy val ObjectTpe: Type = AnyRefClass.toType; lazy val AnyRefTpe: Type = ObjectTpe
    lazy val AnyTpe: Type = AnyClass.toType; lazy val AnyValTpe: Type = AnyValClass.toType
    lazy val NothingTpe: Type = Type(defaultMirror.nothing, defaultMirror); lazy val NullTpe: Type = cls("Null").toType
    lazy val UnitTpe: Type = UnitClass.toType; lazy val BooleanTpe: Type = cls("Boolean").toType
    lazy val ByteTpe: Type = cls("Byte").toType; lazy val ShortTpe: Type = cls("Short").toType; lazy val CharTpe: Type = cls("Char").toType
    lazy val IntTpe: Type = cls("Int").toType; lazy val LongTpe: Type = cls("Long").toType
    lazy val FloatTpe: Type = cls("Float").toType; lazy val DoubleTpe: Type = cls("Double").toType

  // ---- printing, in scala-reflect's style
  private object Show:
    private val short = Set("scala", "java.lang", "scala.Predef", "scala.collection.immutable", "scala.package")
    def tpe(t: Any): String = t match
      case r: tt.TypeRef => pre(r.prefix) + plain(r.name.toString)
      case r: tt.TermRef => pre(r.prefix) + r.name + ".type"
      case a: tt.AppliedType => tpe(a.tycon) + a.args.map { case w: tt.WildcardTypeArg => "_"; case x => tpe(x) }.mkString("[", ",", "]")
      case a: tt.AndType => tpe(a.first) + " with " + tpe(a.second)
      case t: tt.ThisType => tpe(t.tref) + ".this.type"
      case r: tt.TermRefinement => tpe(r.parent) + "{" + (if r.isStable then "val " else "def ") + r.refinedName + (r.refinedType match { case t: tt.Type => ": " + tpe(t); case m: tt.MethodType => m.paramNames.zip(m.paramTypes).map((n, t) => s"$n: ${tpe(t)}").mkString("(", ", ", ")") + ": " + tpe(m.resultType); case _ => "" }) + "}"
      case r: tt.TypeRefinement => tpe(r.parent) + "{type " + r.refinedName + "}"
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
  final case class Constant(value: Any):
    def tpe: Type = defaultMirror.query:
      val d = summon[tc.Context].defn
      val t = value match
        case _: Int => d.IntType; case _: Long => d.LongType; case _: Boolean => d.BooleanType; case _: Double => d.DoubleType; case _: Float => d.FloatType
        case _: Char => d.CharType; case _: Byte => d.ByteType; case _: Short => d.ShortType; case _: Unit => d.UnitType; case _: String => d.StringType
        case null => d.NullType; case c: Type => c; case _ => d.AnyType
      t match { case c: Type => c; case t: tt.Type => Type(t, defaultMirror) }
  final case class Literal(value: Constant) extends Tree { override def toString = value.value match { case s: String => "\"" + s + "\""; case v => String.valueOf(v) } }
  final case class Ident(name: Name)(override val symbol: Symbol) extends Tree { override def toString = name.toString }
  final case class Select(qualifier: Tree, name: Name)(override val symbol: Symbol) extends Tree { override def toString = name.toString }
  final case class Apply(fun: Tree, args: List[Tree])(override val tpe: Type) extends Tree { override def toString = s"new $tpe(${args.mkString(", ")})" }
  final case class NamedArg(lhs: Tree, rhs: Tree) extends Tree { override def toString = s"$lhs = $rhs" }
  final class RefTree(override val symbol: Symbol, text: String) extends Tree { override def toString = text }
  final class Annotation private[reflect] (val tree: Tree)
  private object Annotations:
    private val metas = Set("getter", "setter", "field", "param", "beanGetter", "beanSetter", "companionClass", "companionObject", "companionMethod")
    def on(s: Symbol): List[Annotation] = s.mirror.query:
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
      // Written on the use, as in @(deprecated @getter), or on the annotation's class.
      def onUse(t: tt.TypeOrMethodic): List[ts.ClassSymbol] = t match { case t: tt.AnnotatedType => t.annotation.symbol :: onUse(t.typ); case _ => Nil }
      val use = a.tree match { case tr.Apply(tr.Select(tr.New(tpt), _), _) => onUse(tpt.toType); case _ => Nil }
      (use ++ a.symbol.annotations.map(_.symbol)).filter(_.owner.fullNameOf == "scala.annotation.meta").map(_.name.toString).toSet & metas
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
      case tr.NamedArg(n, x) => NamedArg(Ident(TermName(encoded(n.toString)))(NoSymbol), tree(x, m))
      case tr.Block(_, e) => tree(e, m)
      case tr.Typed(e, _) => tree(e, m)
      case o => ref(o, m)
    private def value(c: tk.Constant, m: Mirror): Any = c.value match { case t: tt.Type => Type(t, m); case v => v }
    private def ref(t: tr.TermTree, m: Mirror)(using tc.Context): Tree =
      val s = t match { case r: tr.TermReferenceTree => r.symbolOption(m); case _ => NoSymbol }
      t match
        case tr.Ident(n) => Ident(TermName(encoded(n.toString)))(s)
        case tr.Select(q, n) => Select(tree(q, m), TermName(encoded(n.toString)))(s)
        case o => new RefTree(s, o.getClass.getSimpleName)
    extension (r: tr.TermReferenceTree) private def symbolOption(m: Mirror)(using tc.Context): Symbol =
      try wrap(r.symbol, m) catch case _: tastyquery.Exceptions.MemberNotFoundException => NoSymbol

  // ---- class files
  private object Binary:
    def symbolOf(c: Class[?])(using ctx: tc.Context): Option[ts.ClassSymbol] =
      if c.isPrimitive then Some(ctx.findTopLevelClass("scala." + (if c == classOf[Unit] then "Unit" else c.getName.capitalize)))
      else if c.isArray then Some(ctx.findTopLevelClass("scala.Array"))
      else candidates(c).headOption
    /** Whether no signature is expected for c. Otherwise a missing symbol is an error, not a class to describe from its bytecode. */
    def unsigned(c: Class[?]): Boolean =
      c.isAnonymousClass || c.isLocalClass || c.isHidden || (c.getDeclaringClass match
        case null => c.getName.contains("$") && !c.getDeclaredFields.exists(_.getName == "MODULE$") && !c.getAnnotations.exists(_.annotationType.getName.startsWith("scala.reflect.Scala"))
        case outer => unsigned(outer))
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
    def isPrimitive(s: ts.ClassSymbol) = primitives.contains(nameOf(s))
    def load(s: ts.ClassSymbol, cl: ClassLoader): Class[?] =
      val n = nameOf(s)
      primitives.getOrElse(n, Class.forName(n, false, cl))

  // ---- type tags
  sealed abstract class WeakTypeTag[T]:
    val mirror: Mirror
    def tpe: Type
    def in(m: Mirror): WeakTypeTag[T]
  object WeakTypeTag:
    def fromEnc[T](e: Enc): WeakTypeTag[T] = new EncWeakTag[T](e, defaultMirror)
    inline given materialize[T]: WeakTypeTag[T] = ${ TagMacro.weak[T] }
  private final class EncWeakTag[T](enc: Enc, val mirror: Mirror) extends WeakTypeTag[T]:
    private lazy val resolved = typeOfEnc(enc, mirror)
    def tpe = mirror.query(resolved)
    def in(m: Mirror) = new EncWeakTag[T](enc, m)
  sealed abstract class TypeTag[T] extends WeakTypeTag[T]:
    def in(m: Mirror): TypeTag[T]
  private final class EncTag[T](enc: Enc, val mirror: Mirror) extends TypeTag[T]:
    private lazy val resolved = typeOfEnc(enc, mirror)
    def tpe = mirror.query(resolved)
    def in(m: Mirror) = new EncTag[T](enc, m)
  private final class FixedTag[T](val tpe: Type, val mirror: Mirror) extends TypeTag[T]:
    def in(m: Mirror) = if m eq mirror then this else throw new IllegalArgumentException(s"Type tag defined in $mirror cannot be migrated to other mirrors.")
  object TypeTag:
    def fromEnc[T](e: Enc): TypeTag[T] = new EncTag[T](e, defaultMirror)
    /** Stands in for scala-reflect's TypeTag(mirror, TypeCreator). */
    def fromType[T](tpe: Type, mirror: Mirror): TypeTag[T] = new FixedTag[T](tpe, mirror)
    inline given materialize[T]: TypeTag[T] = ${ TagMacro.impl[T] }
  private def typeOfEnc(e: Enc, m: Mirror): Type = m.query:
    e match
      case Enc.Free(n, l, h) => new BoundSymbol(n, tt.AbstractTypeBounds(l.resolve, h.resolve), e, m, false).toType
      case _ => Type(e.resolve, m)
  def typeTag[T](using t: TypeTag[T]): TypeTag[T] = t
  def typeOf[T](using t: TypeTag[T]): Type = t.tpe
  def weakTypeTag[T](using t: WeakTypeTag[T]): WeakTypeTag[T] = t
  def weakTypeOf[T](using t: WeakTypeTag[T]): Type = t.tpe
  def symbolOf[T](using t: WeakTypeTag[T]): TypeSymbol = t.tpe.typeSymbol.asType
