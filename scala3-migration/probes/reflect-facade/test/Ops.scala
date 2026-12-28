package optimus.t
import optimus.reflect.universe._
import java.lang.reflect.{Type => JType}

/** Operations that the DAL schema code doesn't use, but other Optimus code does. */
object Ops {
  import Dump.s
  def tagOf[T: TypeTag]: Type = typeTag[T].tpe
  def inList[T: TypeTag]: Type = typeOf[List[T]]
  def weak[T: WeakTypeTag]: Type = weakTypeOf[T]
  def free[T]: Type = weakTypeOf[T]
  case class Applied(args: List[JType], raw: JType) { override def toString = show(raw) + args.map(show).mkString("[", ",", "]") }
  case class Refined(ts: List[JType]) { override def toString = ts.map(show).mkString(" with ") }
  implicit def asType(a: Applied): JType = new JType { override def toString = a.toString }
  implicit def asType(a: Refined): JType = new JType { override def toString = a.toString }
  def show(t: JType): String = t match { case c: Class[_] => c.getName; case o => o.toString }
  // The body of optimus.platform.relational.tree.TypeInfoUtils.extractJavaType, whose answers are stored.
  def extractJavaType(tpe: Type, mirror: Mirror, knownTypes: Map[Symbol, JType] = Map.empty): JType = {
    if (tpe =:= typeOf[Any]) classOf[Object]
    else
      knownTypes.get(tpe.typeSymbol).getOrElse {
        tpe.dealias match {
          case dealiased @ TypeRef(_, _, realArgTypes) =>
            val javaCls = try { mirror.runtimeClass(dealiased) } catch { case e: NoClassDefFoundError => classOf[Object]; case e: Exception => throw e }
            realArgTypes match {
              case Nil => javaCls
              case args => Applied(args.map(a => extractJavaType(a, mirror, knownTypes)), javaCls)
            }
          case TypeBounds(lo, hi) => extractJavaType(hi, mirror, knownTypes)
          case ExistentialType(quantified, underlying) =>
            val quantifiedJavaTypes: Map[Symbol, JType] = quantified.iterator.map(sym => sym -> extractJavaType(sym.typeSignature, mirror, knownTypes)).toMap
            extractJavaType(underlying, mirror, quantifiedJavaTypes ++ knownTypes)
          case t @ SingleType(_, symbol) => extractJavaType(symbol.typeSignature, mirror, knownTypes)
          case t @ PolyType(_, resType) => extractJavaType(resType, mirror, knownTypes)
          case t @ RefinedType(parents, _) => Refined(parents.map(p => extractJavaType(p, mirror, knownTypes)))
          case t @ ThisType(sym) =>
            val stpe = if (sym.isClass) sym.asClass.selfType else sym.typeSignature
            extractJavaType(stpe, mirror, knownTypes)
        }
      }
  }
  // optimus.platform.pickling.PicklingReflectionUtils
  def isScalaEnum(tpe: Type): Boolean = tpe <:< typeOf[Enumeration#Value]
  def getUnderlyingType(tpe: Type): Type = tpe.asInstanceOf[Internal.IType].underlying.asInstanceOf[Type]
  def getOwnerCompanion(tpe: Type): Type = tpe match {
    case RefinedType(parent :: _, _) => getOwnerCompanion(parent)
    case _                           => getUnderlyingType(tpe.asInstanceOf[TypeRef].pre)
  }
  def extractName(tpe: Type): String = extractName((if (isScalaEnum(tpe)) getOwnerCompanion(tpe) else tpe).typeSymbol)
  def extractName(symbol: Symbol): String = symbol.info match { case rt: RefinedType => rt.parents.map(extractName).mkString(" with "); case _ => symbol.fullName }
  def extractCtorArgs(tpe: Type): List[(String, Type)] = tpe.typeSymbol.asClass.primaryConstructor.asMethod.infoIn(tpe).paramLists.head.map { symbol =>
    symbol.name.decodedName.toString -> (symbol.info.typeSymbol.info match { case bounds: TypeBounds => bounds.hi; case _ => symbol.typeSignature })
  }
  def kind(t: Type): String = t match {
    case ExistentialType(q, u) => s"exists ${q.size} ${kind(u)}"; case RefinedType(ps, ds) => ps.map(kind).mkString("refined ", " & ", ds.map(_.name).mkString(" {", ",", "}"))
    case TypeRef(p, y, as) => s"ref ${if (y.name.toString.startsWith("_$")) "_" else y.fullName}" + as.map(kind).mkString("(", ",", ")"); case SingleType(_, y) => "single " + y.fullName; case ThisType(y) => "this " + y.fullName
    case TypeBounds(l, h) => s"bounds ${kind(l)} ${kind(h)}"; case NullaryMethodType(r) => "nullary " + kind(r); case MethodType(ps, r) => ps.map(x => s"${x.name}: ${kind(x.info)}").mkString("method (", ",", ") ") + kind(r)
    case PolyType(ps, r) => s"poly ${ps.map(_.name)} ${kind(r)}"; case ClassInfoType(ps, ds, y) => s"class ${y.fullName} ${ps.map(kind)}"; case _ => "other"
  }
  def main(a: Array[String]): Unit = {
    def p(k: String)(v: => Any): Unit = println(s"$k = ${s(v)}")
    val mirror = runtimeMirror(getClass.getClassLoader)
    p("typeTag")(List(tagOf[List[m.Money]], tagOf[m.Color.Value]))
    for (n <- List("m.Money", "m.Trade", "java.lang.String", "m.Types.Holder", "m.Missing")) p(s"staticClass $n")(mirror.staticClass(n).fullName)
    for (n <- List("m.Shape", "m.Color", "m.Missing")) p(s"staticModule $n")(mirror.staticModule(n).fullName + " " + mirror.reflectModule(mirror.staticModule(n)).instance.getClass.getName)
    p("baseType List/Seq")(typeOf[List[m.Money]].baseType(typeOf[Seq[Any]].typeSymbol))
    p("baseType IntBox/Box")(typeOf[m.Types.IntBox].baseType(typeOf[m.Types.Box[Any]].typeSymbol))
    p("baseType Sub/Named")(typeOf[m.Sub].baseType(typeOf[m.Named].typeSymbol))
    p("baseType unrelated")(typeOf[m.Money].baseType(typeOf[m.Named].typeSymbol) =:= NoType)
    p("erasure List")(typeOf[List[Int]].erasure)
    p("erasure Money")(typeOf[m.Money].erasure)
    p("erasure Int")(typeOf[Int].erasure)
    p("erasure Array")(typeOf[Array[List[Int]]].erasure)
    p("erasure alias")(typeOf[m.Types.Alias].erasure)
    p("runtimeClass Money")(mirror.runtimeClass(typeOf[m.Money]).getName)
    p("runtimeClass List")(mirror.runtimeClass(typeOf[List[Int]]).getName)
    p("runtimeClass Int")(mirror.runtimeClass(typeOf[Int]).getName)
    p("runtimeClass Array")(mirror.runtimeClass(typeOf[Array[Int]]).getName)
    p("knownDirectSubclasses")(typeOf[m.Shape].typeSymbol.asClass.knownDirectSubclasses.map(_.fullName).toList.sorted)
    val money = new m.Money(1.5, "usd"); val t = typeOf[m.Money]
    p("reflectMethod twice")(mirror.reflect(money).reflectMethod(t.member(TermName("twice")).asMethod)())
    p("reflectField extra")(mirror.reflect(money).reflectField(t.member(TermName("extra")).asTerm).get)
    p("reflectField amount")(mirror.reflect(money).reflectField(t.member(TermName("amount")).asTerm).get)

    val types = List("wild" -> typeOf[m.Info[_]], "bounded" -> typeOf[m.Box2[_ <: m.Named]], "higher kinded" -> typeOf[List[m.Fun[List]]], "any" -> typeOf[Any], "anyref" -> typeOf[AnyRef], "nothing" -> typeOf[Nothing], "null" -> typeOf[Null],
      "module" -> typeOf[m.Color.type], "enum" -> typeOf[m.Color.Value], "enum#" -> typeOf[Enumeration#Value], "and" -> typeOf[m.Named with m.Shape], "refined" -> typeOf[m.Named { def extra: Int }],
      "alias" -> typeOf[m.Types.Alias], "array" -> typeOf[Array[m.Money]], "string" -> typeOf[String], "wild array" -> typeOf[Array[_ <: m.Named]], "nested wild" -> typeOf[List[Option[_]]], "map" -> typeOf[Map[_, _ <: m.Named]], "unit" -> typeOf[Unit])
    for ((n, t) <- types) {
      p(s"kind $n")(kind(t)); p(s"typeSymbol $n")(t.typeSymbol.name); p(s"typeArgs $n")(t.typeArgs); p(s"runtimeClass $n")(mirror.runtimeClass(t).getName); p(s"erased class $n")(mirror.runtimeClass(t.erasure).getName)
      p(s"extractJavaType $n")(show(extractJavaType(t, mirror))); p(s"baseClasses $n")(t.baseClasses.map(_.fullName).filterNot(_.contains("<refinement>")))
    }
    for ((n, t) <- types if !Set("any", "nothing", "null")(n)) p(s"extractName $n")(extractName(t))
    p("same key")(List(typeOf[List[m.Types.Alias]].map(_.dealias) == typeOf[List[Option[m.Money]]], typeOf[List[Int]] == typeOf[List[Int]], typeOf[List[Int]].hashCode == typeOf[List[Int]].hashCode, typeOf[List[Int]] == typeOf[List[Long]], typeOf[m.Color.Value] == typeOf[m.Color2.Value]))
    p("map dealias")(typeOf[List[m.Types.Alias]].map(_.dealias))

    val props = mirror.classSymbol(classOf[m.Props[_]]).typeSignature
    for (x <- props.members.toList.filter(x => x.owner.fullName == "m.Props" && x.isMethod && !x.isConstructor && !x.name.toString.contains("$default")).sortBy(x => x.name.toString + x.asMethod.returnType)) {
      p(s"member ${x.name} type")(show(extractJavaType(x.asMethod.returnType, mirror))); p(s"member ${x.name} info")(kind(x.info)); p(s"member ${x.name} paramLists")(x.asMethod.paramLists.map(_.map(_.name)))
      p(s"member ${x.name} infoIn")(kind(x.infoIn(typeOf[m.Props[String]]))); p(s"member ${x.name} asSeenFrom")(kind(x.asMethod.returnType.asSeenFrom(typeOf[m.Props[String]], props.typeSymbol)))
    }
    p("sorted")(typeOf[m.Sub].members.sorted.filter(x => x.isMethod && x.owner.fullName.startsWith("m.") && !x.name.toString.contains("$")).map(x => s"${x.owner.name}.${x.name}"))
    val companion = typeOf[m.Props[Int]].companion
    p("overloaded")(List("over_info", "plain", "missing").map(n => companion.decl(TermName(n)) match { case NoSymbol => "none"; case x => x.asTerm.isOverloaded.toString + x.asTerm.alternatives.size }))
    p("overloaded val")(companion.decl(TermName("plain")).asTerm.alternatives.collect { case x if x.isTerm => x.asTerm }.filter(_.isVal).size)
    p("info argument")(companion.decl(TermName("over_info")).asTerm.info.baseType(typeOf[m.Info[_]].typeSymbol).typeArgs)
    p("class info")(kind(mirror.classSymbol(classOf[m.Sub]).info)); p("generic class info")(kind(props)); p("module info")(kind(typeOf[m.Shape].typeSymbol.companion.typeSignature))
    p("constructor args")(List(typeOf[m.Two], typeOf[m.Poly[Int]], typeOf[m.Props[String]]).map(extractCtorArgs))
    p("appliedType")(List(appliedType(typeOf[List[Int]], List(typeOf[String])), appliedType(typeOf[Map[Int, Int]].typeConstructor, List(typeOf[String], typeOf[m.Money])), appliedType(typeOf[Option[_]], List(typeOf[Int]))))
    p("tag of a parameter")(List(inList[Int], weak[m.Money], inList[List[String]])); p("free parameter")(List(free[Int].typeSymbol.name, free[Int].typeSymbol.isClass, free[Int].typeSymbol.isAbstract))
    p("definitions")(List(definitions.ObjectTpe =:= typeOf[Object], definitions.UnitTpe =:= typeOf[Unit], definitions.AnyTpe =:= typeOf[Any]))
    p("reflectConstructor")(mirror.reflectClass(typeOf[m.Types.IntBox].typeSymbol.asClass).reflectConstructor(typeOf[m.Types.IntBox].decl(termNames.CONSTRUCTOR).asMethod)().getClass)
    val two = typeOf[m.Two].decl(termNames.CONSTRUCTOR).alternatives
    p("reflectConstructor overloaded")(two.map(c => c.asMethod.isPrimaryConstructor -> mirror.reflectClass(typeOf[m.Two].typeSymbol.asClass).reflectConstructor(c.asMethod)(c.asMethod.paramLists.flatten.map(x => if (x.info =:= typeOf[Int]) 1 else "x"): _*)).sortBy(_._1))
    p("constructor of a generic class")(mirror.reflectClass(props.typeSymbol.asClass).reflectConstructor(props.decl(termNames.CONSTRUCTOR).asMethod)("x", 3).getClass)
    p("constructorToJava")(Internal.constructorToJava(mirror, typeOf[m.Two].typeSymbol.asClass.primaryConstructor.asMethod))
    p("value class erasure")(mirror.runtimeClass(typeOf[m.Meter].erasure).getName); p("value class in a constructor")(Internal.constructorToJava(mirror, typeOf[m.Metered].typeSymbol.asClass.primaryConstructor.asMethod))
    val metered = new m.Metered(new m.Meter(1), 2)
    for (n <- List("m", "add")) p(s"value class through $n")(mirror.reflect(metered).reflectMethod(typeOf[m.Metered].decl(TermName(n)).asMethod)((if (n == "m") Nil else List(new m.Meter(3))): _*).asInstanceOf[m.Meter].d)
    p("value class to a constructor")(mirror.reflectClass(typeOf[m.Metered].typeSymbol.asClass).reflectConstructor(typeOf[m.Metered].decl(termNames.CONSTRUCTOR).asMethod)(new m.Meter(3), 1).asInstanceOf[m.Metered].m.d)
    val outer = new m.Outer; p("inner class")(mirror.classSymbol(outer.inner.getClass).fullName); p("inner constructor")(Internal.constructorToJava(mirror, mirror.classSymbol(outer.inner.getClass).primaryConstructor.asMethod))
    for (x <- typeOf[m.Props[Int]].decl(TermName("over")).asTerm.alternatives.map(_.asMethod).sortBy(_.returnType.toString)) p(s"reflectMethod over ${x.returnType}")(mirror.reflect(new m.Props(1, 2)).reflectMethod(x)(if (x.returnType =:= typeOf[Int]) 7 else "seven"))
    p("array erasure")(List(mirror.runtimeClass(typeOf[Array[m.Meter]].erasure), mirror.runtimeClass(typeOf[Array[Unit]].erasure), mirror.runtimeClass(typeOf[Array[Any]].erasure)))
    p("visibility")(typeOf[m.Trade].decls.toList.filter(x => x.isMethod && !x.name.toString.contains("$")).map(x => s"${x.name} ${x.isPublic} ${x.isPrivate} ${x.isProtected}").sorted)
    case class Local(i: Int)
    val unpickled = List("anonymous" -> (new m.Info[Int]("x") with m.Fun[List] {}), "local" -> Local(1), "specialised" -> ((1, 2)), "function" -> new (Int => Int) { def apply(i: Int) = i })
    for ((n, x) <- unpickled) {
      val c = mirror.classSymbol(x.getClass)
      p(s"$n class")(List(c.isTrait, c.isCaseClass, c.isModuleClass, c.companion == NoSymbol, mirror.runtimeClass(c) == x.getClass, mirror.runtimeClass(c.toType) == x.getClass, c == mirror.reflect(x).symbol, c.toType <:< typeOf[m.Info[_]], c.toType <:< typeOf[Product]))
      p(s"$n base classes")(c.baseClasses.tail.map(_.fullName))
    }
    p("names")(List(props.decl(TermName("+")), props.decl(TermName("$plus"))).map(x => (x == NoSymbol, x.name.toString, x.name.decodedName.toString)))
  }
}
