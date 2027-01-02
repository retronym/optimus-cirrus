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

import dotty.tools.dotc
import dotc.core.{Symbols as ds, Types as dt, Contexts as dc, Names as dn, Flags as df, Constants as dk, Annotations as da}
import dotc.core.Contexts.{Context, ctx}
import dotc.core.Symbols.{defn, toDenot}
import dotc.core.NameOps.*
import dotc.core.StdNames.nme
import dotc.core.Decorators.{toTermName, toTypeName}
import dotc.ast.{Trees as tr, tpd}
import java.lang.reflect.{InvocationTargetException, Modifier}
import java.nio.file.{FileSystems, Files, Path, Paths}
import java.util.concurrent.ConcurrentHashMap
import scala.reflect.NameTransformer

type JavaUniverse = universe.type
/** A mirror of the class loader of the class that calls this, as in scala.reflect.runtime. */
inline def currentMirror: universe.Mirror = ${ TagMacro.currentMirror }

/** The part of scala.reflect.runtime.universe that Optimus uses, over the compiler and Java reflection. An experiment: compare the tasty-query one in optimus/platform/projects/reflect. */
object universe:
  // ---- mirrors
  type JavaMirror = Mirror
  final class Mirror private[reflect] (val classLoader: ClassLoader, context: Context):
    /** Runs a query. The compiler's symbols and types load lazily into shared tables that only one thread at a time may use, so
      * queries run under a lock, and this is the only way to get a Context.
      *
      * To avoid deadlocks, a query must not run user code, nor read a lazy val or object that takes the lock when it is initialised. */
    private[reflect] def query[A](body: Context ?=> A): A =
      if !Mirror.unlocked then Mirror.lock.lock()
      try
        val r = body(using context)
        if Mirror.lock.getHoldCount == 1 then Mirror.failOnErrors(context)
        r
      finally if !Mirror.unlocked then Mirror.lock.unlock()
    private[reflect] def nothing: dt.Type = query(defn.NothingType)
    def classSymbol(c: Class[?]): ClassSymbol = query(Binary.symbolOf(c)) match
      case Some(s) => new ClassSymbol(s, this)
      case None if Binary.unsigned(c) => new BytecodeClass(c, this)
      case None => throw ScalaReflectionException(s"no symbol for $c")
    def staticClass(name: String): ClassSymbol = new ClassSymbol(found(s"class $name", static(name, _.toTypeName)), this)
    def staticModule(name: String): ModuleSymbol = staticModuleClass(name).module.asModule
    private def staticModuleClass(name: String) = new ClassSymbol(found(s"object $name", static(name, _.toTermName)), this)
    private def static(name: String, last: String => dn.Name)(using Context): Option[ds.ClassSymbol] =
      val parts = name.split('.').toList
      val owner = parts.init.foldLeft(Option[ds.Symbol](defn.RootClass))((o, n) => o.flatMap(lookup(_, n.toTermName)).map(_.moduleClass))
      owner.flatMap(lookup(_, last(parts.last))).map(s => if s.isTerm then s.moduleClass else s).collect { case c: ds.ClassSymbol if !c.is(df.Package) => c }
    private def found[A](what: String, find: Context ?=> Option[A]): A = query(find).getOrElse(throw ScalaReflectionException(s"$what not found."))
    private def isNothing(t: dt.Type) = query(universe.isNothing(t))
    def runtimeClass(t: Type): Class[?] = t match
      case e: ExistentialType => runtimeClass(e.underlying)
      case r: TypeRef => r.sym match
        case a if r.dealias.proper.exists(isNothing(_)) => throw new ClassNotFoundException("scala.Nothing")
        case c: ClassSymbol if isArray(c.cls) && r.typeArgs.nonEmpty => java.lang.reflect.Array.newInstance(runtimeClass(r.typeArgs.head), 0).getClass
        case c: ClassSymbol => runtimeClass(c)
        case a: TypeMemberSymbol if a.isAliasType => runtimeClass(r.dealias)
        case _ => noClass(t)
      case s: SingleType => s.sym match
        case o: ModuleSymbol => runtimeClass(o.moduleClass.asClass)
        case _ => noClass(t)
      case _ => noClass(t)
    private def isArray(c: ds.ClassSymbol) = query(c == defn.ArrayClass)
    private def noClass(t: Type) = throw new NoClassDefFoundError(s"no Java class corresponding to $t found")
    def runtimeClass(c: ClassSymbol): Class[?] = c match
      case b: BytecodeClass => b.binary
      case _ => Binary.load(query(Binary.nameOf(c.cls)), classLoader)
    def reflectModule(m: ModuleSymbol): ModuleMirror = new ModuleMirror(m, this)
    def reflect(a: Any): InstanceMirror = new InstanceMirror(a, this)
    def reflectClass(c: ClassSymbol): ClassMirror = new ClassMirror(c, this)
    def constructorToJava(m: MethodSymbol): java.lang.reflect.Constructor[?] =
      val c = runtimeClass(m.owner.asClass)
      val outer = if c.getDeclaringClass != null && !Modifier.isStatic(c.getModifiers) then 1 else 0
      Overload.pick(m, this, c.getDeclaredConstructors.toList)(_.getParameterTypes.toList.drop(outer)).getOrElse(throw ScalaReflectionException(s"no constructor $m in $c"))
  object Mirror:
    /** Shared by all mirrors, as in scala-reflect, because a query can compare types of two mirrors. Not a monitor: that would pin a virtual thread. */
    /** For the stress test only. */
    private[reflect] val unlocked = java.lang.Boolean.getBoolean("optimus.reflect.dotc.unlocked")
    private val lock = new java.util.concurrent.locks.ReentrantLock
    private val contexts = new ConcurrentHashMap[List[Path], Context]
    private def paths(cl: ClassLoader): List[Path] = cl match
      case null => Nil
      case u: java.net.URLClassLoader => paths(u.getParent) ++ u.getURLs.map(x => Paths.get(x.toURI))
      case s if s eq ClassLoader.getSystemClassLoader =>
        System.getProperty("java.class.path").split(java.io.File.pathSeparator).toList.map(Paths.get(_))
      case other => paths(other.getParent)
    private[reflect] def contextOf(cl: ClassLoader): Context =
      contexts.computeIfAbsent(paths(cl).filter(Files.exists(_)).distinct, ps =>
        lock.lock()
        try
          val base = new dc.ContextBase
          val start = base.initialCtx.fresh
          start.setSetting(start.settings.classpath, ps.mkString(java.io.File.pathSeparator))
          start.setReporter(new dotc.reporting.StoreReporter(null))
          // One run for the life of the mirror: symbols and types are only valid in the run that made them.
          val run = new dotc.Compiler().newRun(using start)
          run.runContext.withPhase(dotc.core.Phases.typerPhase(using run.runContext))
        finally lock.unlock())
    /** The compiler reports a class that it can't read, and carries on with an error type. */
    private def failOnErrors(c: Context): Unit =
      if c.reporter.hasErrors then
        val es = c.reporter.removeBufferedMessages(using c).filter(_.level >= dotc.interfaces.Diagnostic.ERROR)
        if es.nonEmpty then throw ScalaReflectionException(es.map(_.msg.message).mkString("; "))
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
  private def encoded(n: String): String = if n.startsWith("<") && n.endsWith(">") then n else if n.endsWith(" ") then encoded(n.trim) + " " else NameTransformer.encode(n)

  // ---- symbols. A Scala val is one TASTy symbol, but a getter and a field here, as in scala-reflect.
  private[reflect] enum Role { case Plain, Getter, Field }
  sealed abstract class Symbol(private[reflect] val sym: ds.Symbol, private[reflect] val mirror: Mirror, private[reflect] val role: Role):
    protected def query[A](body: Context ?=> A): A = mirror.query(body)
    private[reflect] def flag(f: Context ?=> ds.Symbol => Boolean): Boolean = sym != null && query(f(sym))
    def name: Name
    def isTerm = false; def isType = false; def isClass = false; def isMethod = false
    def isModule = false; def isModuleClass = false; def isConstructor = false
    def asTerm: TermSymbol = cast(classOf[TermSymbol], "a term")
    def asType: TypeSymbol = cast(classOf[TypeSymbol], "a type")
    def asClass: ClassSymbol = cast(classOf[ClassSymbol], "a class")
    def asMethod: MethodSymbol = cast(classOf[MethodSymbol], "a method")
    def asModule: ModuleSymbol = cast(classOf[ModuleSymbol], "a module")
    def isOverloaded = false
    def alternatives: List[Symbol] = List(this)
    def isImplicit = flag(s => s.isTerm && s.isOneOf(df.GivenOrImplicit))
    def isSynthetic = flag(_.is(df.Synthetic))
    def infoIn(site: Type): Type = typeSignatureIn(site)
    private def cast[A](c: Class[A], what: String): A = if c.isInstance(this) then c.cast(this) else throw ScalaReflectionException(s"$this is not $what")
    def owner: Symbol = if sym == null then NoSymbol else query(sym.maybeOwner match { case o if o.exists => wrap(o, mirror); case _ => NoSymbol })
    def fullName: String = query:
      def go(s: ds.Symbol): List[String] =
        if s == null || !s.exists || s.isEffectiveRoot then Nil
        else if s.is(df.Package) then s.fullName.toString.split('.').toList
        else if s.is(df.ModuleClass) && s.owner.is(df.Package) && (plainName(s) == "package" || plainName(s).endsWith("$package")) then go(s.owner)
        else if s.isTerm && isMethod_(s) then go(s.owner) // a parameter is named after its class, as in scala-reflect
        else go(s.owner) :+ plainName(s)
      ((if sym == null then Nil else go(sym.maybeOwner)) :+ name.toString.trim).map(encoded).mkString(".")
    def isStatic: Boolean = sym == null || query(staticOwner(sym.maybeOwner))
    private def isScalaField = role == Role.Field && !query(Members.isJava(sym))
    def isPublic: Boolean = sym == null || flag(s => s.is(df.Package) || !s.isOneOf(df.Private | df.Protected) && !s.privateWithin.exists) && !isScalaField
    // private[p] is not private, only not public.
    def isPrivate: Boolean = isScalaField || flag(_.is(df.Private))
    def isProtected: Boolean = flag(_.is(df.Protected))
    def isAbstract: Boolean = flag(s => s.isTerm && s.is(df.Deferred))
    def isJavaEnum = false
    def isFinal: Boolean = flag(_.is(df.Final))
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

  sealed abstract class TypeSymbol(s: ds.Symbol, m: Mirror) extends Symbol(s, m, Role.Plain):
    override def isType = true
    def toType: Type
    def isAliasType = false
    def isAbstractType = false
    def isExistential = false
    def typeParams: List[Symbol] = Nil
  final class TypeMemberSymbol(s: ds.Symbol, m: Mirror) extends TypeSymbol(s, m):
    def name = query(TypeName(encoded(plainName(s))))
    override def isAliasType = flag(_.isAliasType)
    override def isAbstractType = !isAliasType
    override def isAbstract = isAbstractType
    def typeSignature = query(s.info match { case dt.TypeAlias(a) => Type(a, m); case b: dt.TypeBounds => new TypeBounds(b, m); case o => Type(o, m) })
    def toType = query(Type(s.typeRef, m))
  /** The symbol behind a wildcard or a type parameter without a tag. It has bounds but no declaration. */
  final class BoundSymbol(n: String, bounds: dt.TypeBounds, private[reflect] val id: Any, m: Mirror, override val isExistential: Boolean) extends TypeSymbol(null, m):
    def name = TypeName(n)
    override def fullName = n
    override def isAbstract = true
    override def isAbstractType = true
    override def owner = NoSymbol
    override def isStatic = false
    def typeSignature = new TypeBounds(bounds, m)
    def toType: Type = new BoundRef(this, bounds, m)
    override def equals(o: Any) = o match { case b: BoundSymbol => b.id == id; case _ => false }
    override def hashCode = id.hashCode
  sealed class ClassSymbol(private[reflect] val cls: ds.ClassSymbol, m: Mirror) extends TypeSymbol(cls, m):
    def name = query(TypeName(encoded(plainName(cls))))
    override def typeParams = query(cls.typeParams.map(wrap(_, m)))
    override def isClass = true
    override def isModuleClass = flag(_.is(df.ModuleClass))
    def isTrait = flag(_.is(df.Trait))
    def isCaseClass = flag(_.is(df.Case))
    def isDerivedValueClass = flag(s => !s.is(df.Trait) && s != defn.AnyValClass && s.asClass.parentSyms.contains(defn.AnyValClass) && !Binary.isPrimitive(cls))
    def isSealed = flag(_.is(df.Sealed))
    override def isAbstract = flag(_.isOneOf(df.AbstractOrTrait))
    override def isJavaEnum = flag(s => s.is(df.JavaDefined) && s.asClass.parentSyms.contains(defn.JavaEnumClass))
    override def isFinal = flag(s => !s.is(df.Module) && s.is(df.Final))
    def module: Symbol = query(if cls.is(df.ModuleClass) && cls.sourceModule.exists then new ModuleSymbol(cls.sourceModule, m) else NoSymbol)
    override def companion: Symbol = query(linked(cls)).fold(NoSymbol)(c => { val s = new ClassSymbol(c, m); if s.isModuleClass then s.module else s })
    def toType: Type = query(Type(cls.appliedRef, m))
    def typeSignature: Type = { val i = new ClassInfoType(cls, m); val ps = typeParams; if ps.isEmpty then i else new PolyType(ps, i) }
    def selfType: Type = query(Type(cls.classInfo.selfType, m))
    def primaryConstructor: Symbol = query { val c = cls.primaryConstructor; if c.exists then wrap(c, m) else NoSymbol }
    private[reflect] def constructors: List[MethodSymbol] = declared(cls, m).collect { case c: MethodSymbol if c.isConstructor => c }
    def baseClasses: List[Symbol] = query(cls.baseClasses.filterNot(_ == defn.MatchableClass)).map(new ClassSymbol(_, m))
    def knownDirectSubclasses: Set[Symbol] = query(cls.children.map {
      case c: ds.ClassSymbol => new ClassSymbol(c, m)
      case t if t.is(df.Module) => new ClassSymbol(t.moduleClass.asClass, m)
      case o => wrap(o, m)
    }).toSet

  /** The nameless class that scala-reflect gives a refinement or an intersection. */
  final class RefinementClass(private[reflect] val refined: RefinedType, c: ds.ClassSymbol, m: Mirror) extends ClassSymbol(c, m):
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

  sealed class TermSymbol(private[reflect] val term: ds.Symbol, m: Mirror, r: Role) extends Symbol(term, m, r):
    override def isTerm = true
    def isVal = role == Role.Field && flag(!_.isOneOf(df.Mutable | df.Lazy | df.Method | df.Module))
    def isVar = role == Role.Field && flag(_.is(df.Mutable))
    def isLazy = flag(_.is(df.Lazy))
    def isParamWithDefault: Boolean = flag(s => s.is(df.HasDefault) || s.name.is(dotc.core.NameKinds.DefaultGetterName))
    def isGetter = role == Role.Getter
    def getter: Symbol = Members.sameRole(term, mirror, Role.Getter).getOrElse(NoSymbol)
    // scala-reflect ends a field's name with a space when it also has a getter.
    def name: Name = query(TermName(encoded(plainName(term)) + (if role == Role.Field && Members.hasGetter(term) && !Members.isScala2Field(term) then " " else "")))
    def isParamAccessor = flag(_.is(df.ParamAccessor))
    def typeSignature: Type = query(signature(term.info, None))
    override def typeSignatureIn(site: Type): Type = site.prefix.fold(typeSignature)(p => query(signature(term.info.asSeenFrom(p, term.owner), Some(site))))
    private def signature(t: dt.Type, site: Option[Type])(using Context): Type =
      if role == Role.Getter then NullaryMethodType(Type(t, m))
      else if !isMethod_(term) then Type(t, m)
      else (t, term.paramSymss) match
        // A constructor has its own copy of the class's type parameters.
        case (p: dt.PolyType, _ :: rest) if term.isConstructor =>
          val c = term.owner.asClass
          val args = site.flatMap(_.proper).map(_.baseType(c)).collect { case a: dt.AppliedType => a.args }.getOrElse(c.typeParams.map(_.typeRef))
          methodic(p.instantiate(args), rest, m)
        case (t, clauses) => methodic(t, clauses, m)
    override def overrides: List[Symbol] = query(term.allOverriddenSymbols.toList).flatMap(Members.sameRole(_, m, role))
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
    override def toType: Type = new BytecodeType(this, query(parents.map(_.toType.proper.get).reduce(dt.AndType(_, _))), m)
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
  final class ParamSymbol(p: ds.Symbol, n: String, t: Type, m: Mirror) extends TermSymbol(p, m, Role.Plain):
    override def name = TermName(encoded(n))
    override def typeSignature = t
    override def typeSignatureIn(site: Type) = t
    override def fullName = if p == null then n else super.fullName
    override def owner = if p == null then NoSymbol else super.owner
    override def equals(o: Any) = if p == null then o.asInstanceOf[AnyRef] eq this else super.equals(o)
  /** A member that exists only in a refinement. */
  final class RefinementMember(r: dt.RefinedType, m: Mirror) extends MethodSymbol(null, m, Role.Plain):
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
    override def typeSignature = methodic(r.refinedInfo, Nil, m)
    override def typeSignatureIn(site: Type) = typeSignature
    override def equals(o: Any) = o.asInstanceOf[AnyRef] eq this
  sealed class MethodSymbol(t: ds.Symbol, m: Mirror, r: Role) extends TermSymbol(t, m, r):
    override def isMethod = true
    override def isConstructor = flag(_.isConstructor)
    def isPrimaryConstructor = isConstructor && owner.asClass.primaryConstructor == this
    def isCaseAccessor = flag(_.is(df.CaseAccessor))
    def paramLists: List[List[Symbol]] = typeSignature.paramLists
    def typeParams: List[Symbol] = typeSignature match { case p: PolyType => p.typeParams; case _ => Nil }
    def returnType: Type = typeSignature.finalResultType
  final class ModuleSymbol(t: ds.Symbol, m: Mirror) extends TermSymbol(t, m, Role.Plain):
    override def isModule = true
    def moduleClass: Symbol = query(t.moduleClass match { case c: ds.ClassSymbol => new ClassSymbol(c, m); case _ => NoSymbol })
    override def companion: Symbol = moduleClass.companion
    override def typeSignature: Type = moduleClass.asClass.toType
    override def typeSignatureIn(site: Type): Type = typeSignature

  /** A declaration of a package or class, unless the compiler only guessed from a file name that there may be one. */
  private def lookup(owner: ds.Symbol, n: dn.Name)(using Context): Option[ds.Symbol] =
    Some(owner.info.decl(n).suchThat(s => s.isType || s.is(df.Module)).symbol).filter(s => s.exists && { s.ensureCompleted(); !s.isAbsent() })
  private def linked(c: ds.ClassSymbol)(using Context): Option[ds.ClassSymbol] = c.linkedClass match { case l: ds.ClassSymbol => Some(l); case _ => None }
  private def isMethod_(s: ds.Symbol)(using Context) = s.is(df.Method)
  private def isNothing(t: dt.Type)(using Context) = t.dealias match { case r: dt.TypeRef => r.symbol == defn.NothingClass; case _ => false }
  private def staticOwner(s: ds.Symbol)(using Context): Boolean = s == null || !s.exists || s.is(df.Package) || s.is(df.ModuleClass) && staticOwner(s.owner)
  private def classOfType(t: dt.Type)(using Context): Option[ds.ClassSymbol] = t.dealias match
    case r: dt.TypeRef => r.symbol match
      case c: ds.ClassSymbol => if c == defn.NothingClass then None else Some(c)
      case s if s.exists => classOfType(s.info.hiBound)
      case _ => None
    case a: dt.AppliedType => classOfType(a.tycon)
    case a: dt.AndType => classOfType(a.tp1)
    case c: dt.ClassInfo => classOfType(c.appliedRef)
    case p: dt.TypeProxy => classOfType(p.underlying)
    case _ => None
  private[reflect] def plainName(s: ds.Symbol)(using Context): String = s.name.stripModuleClassSuffix.toString
  private[reflect] def wrap(s: ds.Symbol, m: Mirror)(using Context): Symbol = s match
    case p if p.is(df.Package) => new PackageSymbol(p.moduleClass match { case c if c.exists => c; case _ => p }, m)
    case c: ds.ClassSymbol => new ClassSymbol(c, m)
    case t if t.isType => new TypeMemberSymbol(t, m)
    case t => Members.views(t, m).headOption.getOrElse(new TermSymbol(t, m, Role.Field))
  final class PackageSymbol(p: ds.Symbol, m: Mirror) extends Symbol(p, m, Role.Plain):
    def name = query(TermName(encoded(plainName(p)))); def typeSignature = NoType
    override def owner: Symbol = query(if p.isRoot then NoSymbol else wrap(p.owner, m))

  private object Members:
    private def inClass(t: ds.Symbol)(using Context) = t.owner.isClass
    def isJava(t: ds.Symbol)(using Context) = t.is(df.JavaDefined)
    // private[this] needs no getter, except where the value is computed on demand or stored in another class.
    def hasGetter(t: ds.Symbol)(using Context): Boolean = inClass(t) && !t.is(df.Method) && !isJava(t) && (!t.isAllOf(df.PrivateLocal) || t.is(df.Lazy) || t.owner.is(df.Trait))
    def hasField(t: ds.Symbol)(using Context): Boolean = !t.isOneOf(df.Method | df.Lazy | df.Deferred) && !t.owner.is(df.Trait)
    def views(t: ds.Symbol, m: Mirror): List[TermSymbol] = m.query:
      if t.is(df.Module) then List(new ModuleSymbol(t, m))
      else if t.is(df.Method) then List(new MethodSymbol(t, m, Role.Plain))
      else if !inClass(t) then List(new TermSymbol(t, m, Role.Plain))
      else if isJava(t) || inClass(t) && isScala2Field(t) then List(new TermSymbol(t, m, Role.Field))
      else if scala2Field(t).nonEmpty then List(new MethodSymbol(t, m, Role.Getter))
      else (if hasGetter(t) then List(new MethodSymbol(t, m, Role.Getter)) else Nil) ++ (if hasField(t) then List(new TermSymbol(t, m, Role.Field)) else Nil)
    // A pickle holds a val's getter and its field, whose name ends with a space. TASTy holds one symbol.
    def isScala2Field(t: ds.Symbol)(using Context) = t.name.toString.endsWith(" ")
    def scala2Field(t: ds.Symbol)(using Context): Option[ds.Symbol] =
      if inClass(t) && t.owner.is(df.Scala2x) then Some(t.owner.info.decl((t.name.toString + " ").toTermName).symbol).filter(_.exists) else None
    private def scala2Getter(t: ds.Symbol)(using Context) = Some(t.owner.info.decl(t.name.toString.trim.toTermName).suchThat(!_.is(df.Method)).symbol).filter(_.exists)
    def sameRole(t: ds.Symbol, m: Mirror, r: Role): Option[TermSymbol] = m.query(if isScala2Field(t) && r == Role.Getter then scala2Getter(t).toList else List(t)).flatMap(views(_, m)).find(v => v.role == r || r != Role.Field && v.isMethod)
  private def declared(c: ds.ClassSymbol, m: Mirror): List[Symbol] = m.query:
    c.ensureCompleted()
    c.info.decls.toList.filter(s => s.exists && !s.isAbsent()).flatMap { s =>
      if s.isConstructor && c.is(df.Trait) && !Members.isJava(s) then Nil
      else if s.is(df.TypeParam) || s.is(df.ModuleClass) then Nil // its module stands for it
      else if s.isOneOf(df.PhantomSymbol) || s.name == dotc.core.StdNames.tpnme.LOCAL_CHILD then Nil // made by the compiler for itself
      else if s.isTerm then Members.views(s, m)
      else List(wrap(s, m))
    }
  private def allMembers(c: ds.ClassSymbol, m: Mirror): List[Symbol] = m.query:
    val base = c.baseClasses.filterNot(_ == defn.MatchableClass)
    val seen = scala.collection.mutable.ListBuffer.empty[Symbol]
    for b <- base; s <- declared(b, m).reverse do
      val inherited = b ne c
      val hidden = inherited && (s.isConstructor || s.isPrivate) || seen.exists(o => (o.role == Role.Field) == (s.role == Role.Field) && overriddenBy(s, o))
      if !hidden then seen += s
    seen.toList
  private def overriddenBy(s: Symbol, o: Symbol)(using Context): Boolean =
    val (a, b) = (s.sym, o.sym)
    a.name == b.name && (if a.isType then b.isType else !b.isType && s.role != Role.Field && ((a eq b) || b.owner.derivesFrom(a.owner) && b.overriddenSymbol(a.owner.asClass) == a))

  // ---- types
  type TypeRefApi = TypeRef; type RefinedTypeApi = RefinedType; type ExistentialTypeApi = ExistentialType; type ConstantTypeApi = ConstantType
  type NullaryMethodTypeApi = NullaryMethodType; type MethodSymbolApi = MethodSymbol
  /** Never made: annotations on types are dropped. */
  sealed abstract class AnnotatedType extends Type(NoType.tpe, defaultMirror) { def annotations: List[Annotation] }
  type AnnotatedTypeApi = AnnotatedType
  sealed class Type private[reflect] (private[reflect] val tpe: dt.Type, private[reflect] val mirror: Mirror):
    protected def query[A](body: Context ?=> A): A = mirror.query(body)
    private[reflect] def proper: Option[dt.Type] = tpe match { case _: (dt.MethodOrPoly | dt.ExprType) => None; case t => Some(t) }
    private[reflect] def prefix: Option[dt.Type] = proper
    /** This type as an argument of another. */
    private[reflect] def asArg: dt.Type = proper.getOrElse(throw ScalaReflectionException(s"$this is not a type argument"))
    /** Applies f to every part of this type, innermost first. */
    def map(f: Type => Type): Type = f(mapOver(f))
    private[reflect] def mapOver(f: Type => Type): Type = query:
      def in(t: dt.Type): dt.Type = Type(t, mirror).map(f).proper.getOrElse(t)
      def bounds(b: dt.TypeBounds): dt.TypeBounds = b match
        case dt.TypeAlias(a) => dt.TypeAlias(in(a))
        case b => dt.TypeBounds(in(b.lo), in(b.hi))
      def head(t: dt.Type): dt.Type = t match
        case r: dt.TypeRef if r.symbol.exists && r.prefix != dt.NoPrefix && !isPackage(r.prefix) => in(r.prefix).select(r.symbol)
        case t => t
      proper.fold(this) {
        case a: dt.AppliedType => Type(head(a.tycon).appliedTo(a.args.map { case w: dt.TypeBounds => bounds(w); case t => in(t) }), mirror)
        case a: dt.AndType => Type(dt.AndType(in(a.tp1), in(a.tp2)), mirror)
        case r: dt.RefinedType => Type(dt.RefinedType(in(r.parent), r.refinedName, r.refinedInfo match { case b: dt.TypeBounds => bounds(b); case o: (dt.MethodOrPoly | dt.ExprType) => o; case t => in(t) }), mirror)
        case t => Type(head(t), mirror)
      }
    private def mapped(f: Context ?=> dt.Type => dt.Type): Type = proper.fold(this)(t => Type(query(f(t)), mirror))
    def exists(p: Type => Boolean): Boolean = { var r = false; map { t => r ||= p(t); t }; r }
    def contains(s: Symbol): Boolean = exists(_.typeSymbol == s)
    def dealias: Type = mapped(_.dealias)
    def widen: Type = mapped { case s: dt.SingletonType => s.underlying; case t => t }
    def asSeenFrom(pre: Type, owner: Symbol): Type = pre.prefix.fold(this)(p => mapped(_.asSeenFrom(p, owner.sym)))
    /** As in scala.reflect.internal: a value's type, or the type under a wildcard's quantifier. Any other type is its own. */
    def underlying: Type = this
    def typeConstructor: Type = proper match { case Some(a: dt.AppliedType) => query(Type(a.tycon, mirror)); case _ => this }
    def typeParams: List[Symbol] = proper match { case Some(r: dt.TypeRef) => cls.fold(Nil)(c => query(c.typeParams.map(wrap(_, mirror)))); case _ => Nil }
    def takesTypeArgs: Boolean = typeParams.nonEmpty
    def <:<(o: Type): Boolean = (proper, o.proper) match
      case (Some(a), Some(b)) => query(a frozen_<:< b)
      case _ => false
    def =:=(o: Type): Boolean = (proper, o.proper) match
      case (Some(a), Some(b)) => query(a frozen_=:= b)
      case _ => false
    // scala-reflect shares equal types, and code uses them as map keys.
    private lazy val ownKey: Any = query(Key.of(tpe))
    private[reflect] def key: Any = query(ownKey)
    override def equals(o: Any): Boolean = o match { case t: Type => (t eq this) || t.getClass == getClass && t.key == key; case _ => false }
    override def hashCode: Int = key.hashCode
    def typeSymbol: Symbol = proper.fold(NoSymbol)(t => symOf(t))
    private def symOf(t: dt.Type): Symbol = query(t.dealias match
      case r: dt.TypeRef => if r.symbol.exists then wrap(r.symbol, mirror) else NoSymbol
      case a: dt.AppliedType => symOf(a.tycon)
      case r: (dt.AndType | dt.RefinedOrRecType) => new RefinedType(r, mirror).typeSymbol
      case p: dt.TypeProxy => symOf(p.underlying)
      case x => classOfType(x).fold(NoSymbol)(new ClassSymbol(_, mirror)))
    def termSymbol: Symbol = proper match
      case Some(r: dt.TermRef) => query(if r.symbol.exists then wrap(r.symbol, mirror) else NoSymbol)
      case _ => NoSymbol
    def typeArgs: List[Type] = proper match
      case Some(a: dt.AppliedType) => argsOf(a)
      case _ => Nil
    private[reflect] def argsOf(a: dt.AppliedType): List[Type] = query(a.args.zipWithIndex.map {
      case (w: dt.TypeBounds, i) => new BoundSymbol("_$" + (i + 1), w, (a, i), mirror, true).toType // equal bounds are one object
      case (t, _) => Type(t, mirror)
    })
    def finalResultType: Type = this
    def resultType: Type = this
    def paramLists: List[List[Symbol]] = Nil
    private[reflect] def cls: Option[ds.ClassSymbol] = proper.flatMap(t => query(classOfType(t)))
    def baseClasses: List[Symbol] = typeSymbol match
      case r: RefinementClass => r.baseClasses
      case n if n != NoSymbol && cls.isEmpty => List(n, definitions.AnyClass) // Nothing
      case _ => cls.fold(Nil)(new ClassSymbol(_, mirror).baseClasses)
    def baseType(s: Symbol): Type = (proper, s.sym) match
      case (Some(t), c: ds.ClassSymbol) => query(t.baseType(c) match { case b if b.exists => Type(b, mirror); case _ => NoType })
      case _ => NoType
    def members: MemberScope = new MemberScope(cls.fold(Nil)(allMembers(_, mirror)), true)
    def decls: MemberScope = new MemberScope(cls.fold(Nil)(declared(_, mirror)), false)
    def member(n: Name): Symbol = named(members, n)
    def decl(n: Name): Symbol = named(decls, n)
    private def named(ss: MemberScope, n: Name): Symbol = ss.toList.filter(_.name == n) match
      case Nil => NoSymbol
      case List(s) => s
      case many => many.collect { case t: TermSymbol => t } match { case Nil => many.head; case ts => new OverloadedSymbol(ts, mirror) }
    def companion: Type = cls.flatMap(c => query(linked(c))).fold(NoType)(new ClassSymbol(_, mirror).toType)
    private[reflect] def arrayElement: Option[Type] = proper.map(t => query(t.dealias)) match
      case Some(a: dt.AppliedType) if cls.contains(query(defn.ArrayClass)) => Some(query(Type(a.args.head.hiBound, mirror)))
      case _ => None
    def erasure: Type = typeSymbol match
      case c: ClassSymbol if c.isDerivedValueClass =>
        query(c.cls.info.decls.toList.find(t => t.isTerm && t.is(df.ParamAccessor))).map(t => new TermSymbol(t, mirror, Role.Field).typeSignatureIn(this).erasure).getOrElse(boxedErasure)
      case _ => boxedErasure
    /** The erasure of a value class inside an array is the class itself. */
    private def boxedErasure: Type = arrayElement.flatMap(_.boxedErasure.proper) match
      case Some(e) => query(Type(defn.ArrayOf(e), mirror))
      case None => proper.map(t => Type(query(t.dealias), mirror)) match
        case Some(r: RefinedType) => r.dominator.erasure
        case _ => query(cls.fold(this) { c =>
          if c == defn.AnyClass || c == defn.AnyValClass then Type(defn.ObjectType, mirror)
          else if c == defn.UnitClass then mirror.staticClass("scala.runtime.BoxedUnit").toType
          else Type(c.typeRef, mirror)
        })
    override def toString: String = query(Show.tpe(tpe))
  object Type:
    private[reflect] def apply(t: dt.Type, m: Mirror): Type = m.query:
      t match
        case t if t.isRepeatedParam => apply(defn.SeqType.appliedTo(t.argInfos.head.hiBound), m)
        case b: dt.ExprType => apply(b.resType, m)
        case a: dt.AnnotatedType => apply(a.parent, m)
        case f: dt.FlexibleType => apply(f.hi, m)
        case v: dt.TypeVar => apply(v.underlying, m)
        case a: dt.AppliedType if a.args.exists(_.isInstanceOf[dt.TypeBounds]) => new ExistentialType(a, m)
        case r: (dt.TypeRef | dt.AppliedType) => new TypeRef(r, m)
        case r: dt.TermRef => new SingleType(r, m)
        case r: dt.ThisType => new ThisType(r, wrap(r.cls, m), m)
        case c: dt.ConstantType => new ConstantType(c, m)
        case r: (dt.AndType | dt.RefinedOrRecType) => new RefinedType(r, m)
        case o: dt.MethodOrPoly => methodic(o, Nil, m)
        case b: dt.TypeBounds => new TypeBounds(b, m)
        case c: dt.ClassInfo => new ClassInfoType(c.cls, m)
        case o => new Type(o, m)
  private object Key:
    def of(t: Any)(using Context): Any = t match
      case r: dt.NamedType => named(r)
      case t: dt.ThisType => ("this", t.cls)
      case a: dt.AppliedType => of(a.tycon) :: a.args.map(of)
      case a: dt.AndType => ("and", of(a.tp1), of(a.tp2))
      case b: dt.TypeBounds => ("bounds", of(b.lo), of(b.hi))
      case r: dt.RefinedType => (of(r.parent), r.refinedName, of(r.refinedInfo))
      case m: dt.MethodType => (m.paramInfos.map(of), of(m.resType))
      case e: dt.ExprType => ("expr", of(e.resType))
      case c: dt.ConstantType => ("constant", c.value.value)
      case o => o
    private def named(r: dt.NamedType)(using Context): Any =
      val s = r.symbol
      if !s.exists then (r.name, of(r.prefix)) else if staticOwner(s.owner) then s else (s, of(r.prefix))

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
  sealed class TypeRef private[reflect] (t: dt.Type, m: Mirror) extends Type(t, m):
    private def head = t match { case a: dt.AppliedType => a.tycon; case o => o }
    def pre: Type = head match
      case r: dt.TypeRef => prefixType(r.prefix, m)
      case _ => NoPrefix
    /** Unlike typeSymbol, this is the alias if the type names one. */
    def sym: Symbol = head match
      case r: dt.TypeRef => query(if r.symbol.exists then wrap(r.symbol, m) else NoSymbol)
      case _ => typeSymbol
    def args: List[Type] = typeArgs
    // The type under a quantifier refers to the quantified symbols, so it stays a TypeRef.
    override def dealias: Type = (t, query(t.dealias)) match
      case (a: dt.AppliedType, d: dt.AppliedType) if a.args.exists(_.isInstanceOf[dt.TypeBounds]) => new TypeRef(d, m)
      case (_, d) => Type(d, m)
  object TypeRef { def unapply(t: TypeRef): Some[(Type, Symbol, List[Type])] = Some((t.pre, t.sym, t.typeArgs)) }
  /** A reference to a wildcard, or to a type parameter without a tag. */
  final class BoundRef private[reflect] (s: BoundSymbol, bounds: dt.TypeBounds, m: Mirror) extends TypeRef(bounds.hi, m):
    override def pre = NoPrefix
    override def sym = s
    override def typeSymbol = s
    override def typeArgs = Nil
    override def dealias = this
    override private[reflect] def mapOver(f: Type => Type) = this
    override private[reflect] def asArg = if s.isExistential then bounds else super.asArg
    override private[reflect] def key = s
    override def toString = s.name.toString
  final class BytecodeType private[reflect] (c: BytecodeClass, parents: dt.Type, m: Mirror) extends TypeRef(parents, m):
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
  private def isPackage(p: dt.Type)(using Context) = p match
    case t: dt.TermRef => t.symbol.is(df.Package)
    case t: dt.ThisType => t.cls.is(df.Package)
    case _ => false
  private def prefixType(p: dt.Type, m: Mirror): Type = m.query:
    p match
      case dt.NoPrefix => NoPrefix
      case p if isPackage(p) => new ThisType(m.nothing, wrap(p.classSymbol, m), m)
      case t => Type(t, m)
  final class SingleType private[reflect] (t: dt.TermRef, m: Mirror) extends Type(t, m):
    def pre: Type = prefixType(t.prefix, m)
    def sym: Symbol = termSymbol
    override def underlying: Type = Type(query(t.underlying), m)
  object SingleType { def unapply(t: SingleType): Some[(Type, Symbol)] = Some((t.pre, t.sym)) }
  final class ThisType private[reflect] (t: dt.Type, val sym: Symbol, m: Mirror) extends Type(t, m):
    override private[reflect] def proper = if sym.isClass then super.proper else None
    override private[reflect] def key = sym
    override def underlying: Type = t match { case t: dt.ThisType => Type(query(t.underlying), m); case _ => this }
    override def toString = if sym.isClass then super.toString else sym.fullName
  object ThisType { def unapply(t: ThisType): Some[Symbol] = Some(t.sym) }
  final class ConstantType private[reflect] (t: dt.ConstantType, m: Mirror) extends Type(t, m):
    def value: Constant = Constant(t.value.value match { case x: dt.Type => Type(x, m); case v => v })
    override def underlying: Type = Type(query(t.underlying), m)
  object ConstantType { def unapply(t: ConstantType): Some[Constant] = Some(t.value) }
  /** `C[_]`: its underlying type is C applied to the quantified symbols. */
  final class ExistentialType private[reflect] (t: dt.AppliedType, m: Mirror) extends Type(t, m):
    def quantified: List[Symbol] = argsOf(t).collect { case b: BoundRef => b.sym }
    // The underlying type's arguments are the quantified symbols; these are free of them.
    override def typeArgs: List[Type] = query(t.args.map(a => Type(a.hiBound, m)))
    override def underlying: Type = new TypeRef(t, m)
  object ExistentialType { def unapply(t: ExistentialType): Some[(List[Symbol], Type)] = Some((t.quantified, t.underlying)) }
  final class RefinedType private[reflect] (t: dt.AndType | dt.RefinedOrRecType, m: Mirror) extends Type(t, m):
    private lazy val parts: (List[dt.Type], List[Symbol]) =
      def go(t: dt.Type): (List[dt.Type], List[Symbol]) = t match
        case a: dt.AndType => { val (p, d) = go(a.tp1); val (q, e) = go(a.tp2); (p ++ q, d ++ e) }
        case r: dt.RefinedType =>
          val (p, d) = go(r.parent)
          (p, d :+ (r.refinedInfo match { case b: dt.TypeBounds => new BoundSymbol(r.refinedName.toString, b, r, m, false); case _ => new RefinementMember(r, m) }))
        case r: dt.RecType => go(r.parent)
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
  final class TypeBounds private[reflect] (b: dt.TypeBounds, m: Mirror) extends Type(b.hi, m):
    def lo: Type = Type(b.lo, m); def hi: Type = Type(b.hi, m)
    override private[reflect] def asArg = b
    override private[reflect] def key = query(Key.of(b))
  object TypeBounds { def unapply(t: TypeBounds): Some[(Type, Type)] = Some((t.lo, t.hi)) }
  /** Exists only during type inference, so runtime code can name it but never meets one. */
  final class BoundedWildcardType private (val bounds: TypeBounds) extends Type(bounds.tpe, bounds.mirror)
  object BoundedWildcardType { def unapply(t: BoundedWildcardType): Some[TypeBounds] = Some(t.bounds) }

  /** The declared shape of a class, as opposed to a reference to it. */
  sealed trait ClassInfoTypeApi { def parents: List[Type]; def decls: MemberScope }
  final class ClassInfoType(c: ds.ClassSymbol, m: Mirror) extends Type(m.query(c.typeRef), m), ClassInfoTypeApi:
    override private[reflect] def prefix = Some(query(c.thisType))
    override private[reflect] def cls = Some(c)
    def parents = query(c.parentTypes.filterNot(_.isRef(defn.MatchableClass))).map(Type(_, m))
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
  final class MethodType private[reflect] (t: dt.MethodType, val params: List[Symbol], override val resultType: Type) extends Type(t, resultType.mirror):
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
  private[reflect] def methodic(t: dt.Type, clauses: List[List[ds.Symbol]], m: Mirror, nullary: Boolean = true): Type = m.query:
    t match
      case t: dt.MethodType =>
        val (syms, rest) = clauses match { case ps :: r => (ps, r); case _ => (Nil, Nil) }
        val ps = t.paramNames.zip(t.paramInfos).zipWithIndex.map { case ((n, p), i) => new ParamSymbol(syms.lift(i).orNull, n.toString, Type(p, m), m) }
        new MethodType(t, ps, methodic(if syms.isEmpty then t.resType else t.instantiate(syms.map(_.termRef)), rest, m, false))
      case t: dt.PolyType => clauses match
        case tps :: r => new PolyType(tps.map(wrap(_, m)), methodic(t.instantiate(tps.map(_.typeRef)), r, m))
        case _ => methodic(t.instantiate(t.paramInfos.map(_.hi)), Nil, m)
      case t: dt.ExprType => NullaryMethodType(Type(t.resType, m))
      case t => if nullary then NullaryMethodType(Type(t, m)) else Type(t, m)

  def appliedType(tycon: Type, args: List[Type]): Type = if args.isEmpty then tycon else
    tycon.typeConstructor.proper match
      case Some(t) if tycon.typeSymbol != definitions.AnyClass && !tycon.mirror.query(isNothing(t)) => Type(tycon.mirror.query(t.appliedTo(args.map(_.asArg))), tycon.mirror)
      case _ => tycon
  def appliedType(tycon: Type, args: Type*)(using DummyImplicit): Type = appliedType(tycon, args.toList)
  def appliedType(sym: Symbol, args: List[Type]): Type = appliedType(sym.asType.toType, args)
  def appliedType(sym: Symbol, args: Type*): Type = appliedType(sym.asType.toType, args.toList)
  object definitions:
    private def d(c: Context ?=> ds.ClassSymbol): ClassSymbol = new ClassSymbol(defaultMirror.query(c), defaultMirror)
    lazy val AnyClass: ClassSymbol = d(defn.AnyClass)
    lazy val AnyRefClass: ClassSymbol = d(defn.ObjectClass)
    lazy val AnyValClass: ClassSymbol = d(defn.AnyValClass)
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
    def tpe(t: dt.Type)(using Context): String = t match
      case t if isNothing(t) => "Nothing"
      case r: dt.TypeRef => pre(r.prefix) + plain(r.name.toString)
      case r: dt.TermRef => pre(r.prefix) + r.name + ".type"
      case a: dt.AppliedType => tpe(a.tycon) + a.args.map { case w: dt.TypeBounds => "_"; case x => tpe(x) }.mkString("[", ",", "]")
      case a: dt.AndType => tpe(a.tp1) + " with " + tpe(a.tp2)
      case t: dt.ThisType => tpe(t.tref) + ".this.type"
      case dt.RefinedType(p, n, _: dt.TypeBounds) => tpe(p) + "{type " + n + "}"
      case dt.RefinedType(p, n, i) => tpe(p) + "{" + (if i.isInstanceOf[dt.ExprType | dt.MethodOrPoly] then "def " else "val ") + n + (i match { case e: dt.ExprType => ": " + tpe(e.resType); case m: dt.MethodType => m.paramNames.zip(m.paramInfos).map((n, t) => s"$n: ${tpe(t)}").mkString("(", ", ", ")") + ": " + tpe(m.resType); case t: dt.PolyType => ""; case t => ": " + tpe(t) }) + "}"
      case x => String.valueOf(x)
    private def plain(s: String) = s.stripSuffix("$")
    private def pre(p: dt.Type)(using Context): String = p match
      case dt.NoPrefix => ""
      case p if isPackage(p) => if p.classSymbol.isEffectiveRoot then "" else { val n = p.classSymbol.fullName.toString; if short(n) then "" else n + "." }
      case t: dt.TermRef => if t.name.toString == "Predef" || t.name.toString == "package" then "" else pre(t.prefix) + t.name + "."
      case t: dt.ThisType => plain(tpe(t.tref)) + "."
      case t => tpe(t) + "#"

  // ---- annotations
  sealed abstract class Tree { def tpe: Type = NoType; def symbol: Symbol = NoSymbol }
  final case class Constant(value: Any):
    def tpe: Type = defaultMirror.query:
      val t = value match
        case _: Int => defn.IntType; case _: Long => defn.LongType; case _: Boolean => defn.BooleanType; case _: Double => defn.DoubleType; case _: Float => defn.FloatType
        case _: Char => defn.CharType; case _: Byte => defn.ByteType; case _: Short => defn.ShortType; case _: Unit => defn.UnitType; case _: String => defn.StringType
        case null => defn.NullType; case c: Type => c; case _ => defn.AnyType
      t match { case c: Type => c; case t: dt.Type => Type(t, defaultMirror) }
  final case class Literal(value: Constant) extends Tree { override def toString = value.value match { case s: String => "\"" + s + "\""; case v => String.valueOf(v) } }
  final case class Ident(name: Name)(override val symbol: Symbol) extends Tree { override def toString = name.toString }
  final case class Select(qualifier: Tree, name: Name)(override val symbol: Symbol) extends Tree { override def toString = name.toString }
  final case class Apply(fun: Tree, args: List[Tree])(override val tpe: Type) extends Tree { override def toString = s"new $tpe(${args.mkString(", ")})" }
  final case class NamedArg(lhs: Tree, rhs: Tree) extends Tree { override def toString = s"$lhs = $rhs" }
  final class RefTree(override val symbol: Symbol, text: String) extends Tree { override def toString = text }
  final class Annotation private[reflect] (val tree: Tree)
  private object Annotations:
    private val metas = Set("getter", "setter", "field", "param", "beanGetter", "beanSetter", "companionClass", "companionObject", "companionMethod")
    // The compiler records some facts about a class as annotations. The source has no such annotation.
    private val internal = List("scala.annotation.internal.", "scala.annotation.unchecked.uncheckedVariance")
    def on(s: Symbol): List[Annotation] = s.mirror.query:
      if s.sym == null then Nil
      else s.sym.annotations.filter(a => !internal.exists(a.symbol.fullName.toString.startsWith) && targets(a, s)).map(a => new Annotation(tree(a.tree, s.mirror)))
    // Which half of a val an annotation lands on is set by its class's meta-annotations.
    private def targets(a: da.Annotation, s: Symbol)(using Context): Boolean = s.role match
      case Role.Plain => true
      case _ if Members.isScala2Field(s.sym) || Members.scala2Field(s.sym).nonEmpty => true // the pickle has them on the right half
      case r =>
        val m = metaOf(a)
        if m.isEmpty then r == Role.Field && !s.sym.is(df.ParamAccessor)
        else r == Role.Getter && m("getter") || r == Role.Field && m("field")
    private def metaOf(a: da.Annotation)(using Context): Set[String] =
      // Written on the use, as in @(deprecated @getter), or on the annotation's class.
      def onUse(t: dt.Type): List[ds.Symbol] = t match { case t: dt.AnnotatedType => t.annot.symbol :: onUse(t.parent); case _ => Nil }
      val use = a.tree match { case tr.Apply(tr.Select(tr.New(tpt), _), _) => onUse(tpt.tpe); case _ => Nil }
      (use ++ a.symbol.annotations.map(_.symbol)).filter(_.owner.fullName.toString == "scala.annotation.meta").map(_.name.toString).toSet & metas
    /** For a parameter of a Java annotation that the use doesn't set, the compiler makes an argument `_`. */
    private def defaulted(t: tpd.Tree) = t match { case tr.NamedArg(_, tr.Ident(n)) => n == nme.WILDCARD; case _ => false }
    private def tree(t: tpd.Tree, m: Mirror)(using Context): Tree = t match
      case tr.Apply(f, args) =>
        val tp = f match
          case tr.Select(tr.New(tpt), _) => Type(tpt.tpe, m)
          case tr.TypeApply(tr.Select(tr.New(tpt), _), _) => Type(tpt.tpe, m)
          case _ => NoType
        Apply(ref(f, m), args.filterNot(defaulted).map(tree(_, m)))(tp)
      case tr.Literal(c) => Literal(Constant(value(c, m)))
      case tr.NamedArg(n, x) => NamedArg(Ident(TermName(encoded(n.toString)))(NoSymbol), tree(x.asInstanceOf[tpd.Tree], m))
      case tr.Block(_, e) => tree(e, m)
      case tr.Typed(e, _) => tree(e, m)
      case o => ref(o, m)
    private def value(c: dk.Constant, m: Mirror)(using Context): Any = c.value match { case t: dt.Type => Type(t, m); case v => v }
    private def ref(t: tpd.Tree, m: Mirror)(using Context): Tree =
      val s = if t.symbol.exists && t.symbol.isTerm then wrap(t.symbol, m) else NoSymbol
      t match
        case tr.Ident(n) => Ident(TermName(encoded(n.toString)))(s)
        case tr.Select(q, n) => Select(tree(q, m), TermName(encoded(n.toString)))(s)
        case o => new RefTree(s, o.getClass.getSimpleName)

  // ---- class files
  private object Binary:
    def symbolOf(c: Class[?])(using Context): Option[ds.ClassSymbol] =
      if c.isPrimitive then lookup(defn.ScalaPackageClass, (if c == classOf[Unit] then "Unit" else c.getName.capitalize).toTypeName).map(_.asClass)
      else if c.isArray then Some(defn.ArrayClass.asClass)
      else candidates(c).headOption
    /** Whether no signature is expected for c. Otherwise a missing symbol is an error, not a class to describe from its bytecode. */
    def unsigned(c: Class[?]): Boolean =
      c.isAnonymousClass || c.isLocalClass || c.isHidden || (c.getDeclaringClass match
        case null => c.getName.contains("$") && !c.getDeclaredFields.exists(_.getName == "MODULE$") && !c.getAnnotations.exists(_.annotationType.getName.startsWith("scala.reflect.Scala"))
        case outer => unsigned(outer))
    // A class nested in an object names the companion class as its outer class, which may exist only in bytecode.
    private def candidates(c: Class[?])(using Context): List[ds.ClassSymbol] =
      val outer = c.getDeclaringClass
      val simple = if outer == null then c.getName.substring(c.getName.lastIndexOf('.') + 1) else c.getName.stripPrefix(outer.getName).stripPrefix("$")
      val names = if simple.endsWith("$") then List(decode(simple.stripSuffix("$")).toTermName) else List(decode(simple).toTypeName, decode(simple).toTermName)
      def in(o: ds.Symbol) = names.flatMap(lookup(o, _)).map(s => if s.isTerm then s.moduleClass else s).collect { case k: ds.ClassSymbol => k }
      if outer != null then candidates(outer).flatMap(in)
      else if c.getPackageName.isEmpty then in(defn.EmptyPackageClass)
      else c.getPackageName.split('.').foldLeft(Option[ds.Symbol](defn.RootClass))((o, n) => o.flatMap(_.info.decl(n.toTermName).suchThat(_.is(df.Package)).symbol match { case s if s.exists => Some(s.moduleClass); case _ => None })).toList.flatMap(in)
    private def decode(s: String) = NameTransformer.decode(s)
    def nameOf(s: ds.ClassSymbol)(using Context): String =
      val own = NameTransformer.encode(plainName(s)) + (if s.is(df.ModuleClass) then "$" else "")
      s.owner match
        case p if p.is(df.Package) => if p.isEffectiveRoot then own else p.fullName.toString + "." + own
        case o: ds.ClassSymbol => nameOf(o).stripSuffix("$") + "$" + own
        case _ => throw ScalaReflectionException(s"local class $s")
    private val primitives = List(classOf[Int], classOf[Long], classOf[Double], classOf[Float], classOf[Boolean], classOf[Byte], classOf[Short], classOf[Char], classOf[Unit])
      .map(c => (if c == classOf[Unit] then "scala.Unit" else "scala." + c.getName.capitalize) -> c).toMap
    def isPrimitive(s: ds.ClassSymbol)(using Context) = primitives.contains(nameOf(s))
    def load(n: String, cl: ClassLoader): Class[?] =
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
      case Enc.Free(n, l, h) => new BoundSymbol(n, dt.TypeBounds(l.resolve, h.resolve), e, m, false).toType
      case _ => Type(e.resolve, m)
  def typeTag[T](using t: TypeTag[T]): TypeTag[T] = t
  def typeOf[T](using t: TypeTag[T]): Type = t.tpe
  def weakTypeTag[T](using t: WeakTypeTag[T]): WeakTypeTag[T] = t
  def weakTypeOf[T](using t: WeakTypeTag[T]): Type = t.tpe
  def symbolOf[T](using t: WeakTypeTag[T]): TypeSymbol = t.tpe.typeSymbol.asType
