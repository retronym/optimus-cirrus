package optimus.t
import optimus.platform.util._
import optimus.platform.util.dalschema._
import optimus.platform.metadatas.internal.ClassMetaData
import optimus.reflect.universe._

object Dump {
  def s(v: => Any): String = try String.valueOf(v) catch { case e: Throwable => "FAILS " + e.getClass.getSimpleName + ": " + String.valueOf(e.getMessage).takeWhile(_ != '\n').take(120) }
  def names(cs: Iterable[ClassInfo]) = cs.map(_.fullName).toList.sorted.mkString(", ")
  def params(as: List[AnnotationInfo]) = as.map(a => a.shortName + a.parameters.map { case (k, v) => k + "=" + v }.mkString("(", ",", ")") + a.inheritedFrom.fold("")(f => " from " + f.owner.fullName)).sorted.mkString(" ")
  def info(label: String, c: ClassInfo): Unit = {
    def p(k: String)(v: => Any): Unit = println(s"$label $k = ${s(v)}")
    p("flags")(List("trait" -> c.isTrait, "abstract" -> c.isAbstract, "object" -> c.isObject, "event" -> c.isEvent, "embeddable" -> c.isEmbeddable, "entity" -> c.isEntity,
      "enum" -> c.isEnumeration, "javaEnum" -> c.isJavaEnumeration, "final" -> c.isFinal, "option" -> c.isOption, "collection" -> c.isCollection, "map" -> c.isMap,
      "projected" -> c.isProjected, "contained" -> c.isContained, "nonStorable" -> c.isKnownNonStorable).collect { case (n, true) => n }.mkString(","))
    p("names")(List(c.fullName, c.className, c.localName(), c.localName(true), c.namespace).mkString(" | "))
    p("annotations")(params(c.annotations))
    p("directChildren")(names(c.directChildren()))
    p("parents")(names(c.parents()))
    p("field order")(c.fields().map(_.name).mkString(","))
    for (f <- scala.util.Try(c.fields().toList).getOrElse(Nil).sortBy(_.name)) {
      p(s"field [${f.name}]")(s"${f.returnType.fullName} owner=${f.owner.fullName}" + List("public" -> f.isPublic, "key" -> f.isKey, "indexed" -> f.isIndexed, "unique" -> f.isIndexedUnique,
        "queryable" -> f.isIndexedQueryable, "byEref" -> f.isIndexedQueryByEref, "projected" -> f.isProjected, "projIndexed" -> f.isProjectedIndexed, "projQueryable" -> f.isProjectedQueryable)
        .collect { case (n, true) => n }.mkString(" ", ",", ""))
      p(s"field [${f.name}] association")(f.association() match {
        case Association.ManyToMany(a, b, i) => s"ManyToMany(${a.fullName}, ${b.fullName}, $i)"
        case a => a.getClass.getSimpleName + "(" + a.allReferences.map(_.fullName).mkString(",") + ")"
      })
      p(s"field [${f.name}] annotations")(params(f.annotations))
    }
  }
  def main(a: Array[String]): Unit = {
    val t0 = System.nanoTime
    val classes = List("m.Money", "m.Two", "m.Poly", "m.Named", "m.Trade", "m.Sub", "m.Mix", "m.Mixed", "m.Ev", "m.Shape", "m.Shape$Unit1$", "m.Shape$Circle", "m.Shape$Sq", "m.Shape$Deep",
      "m.Color$", "m.Types$Holder", "m.Types$IntBox", "m.Types$Box", "m.a$minusb", "java.util.concurrent.TimeUnit")
    for (c <- classes) info(c, ClassInfo.fromName(c))
    val first = System.nanoTime
    println("== instance values")
    val money = new m.Money(1.5, "usd"); val mt = typeOf[m.Money]
    for (x <- ReflectionHelper.candidateMembersFor(mt).toList.sortBy(_.fullName).distinct if x.owner.fullName.startsWith("m.")) println(s"value ${x.name}| = ${s(ReflectionHelper.reflectValue(money, x))}")
    println("constructor = " + s(typeOf[m.Two].typeSymbol.asClass.primaryConstructor.asMethod.paramLists.map(_.map(_.name.toString))))
    println("module = " + s(runtimeMirror(getClass.getClassLoader).reflectModule(typeOf[m.Shape].companion.typeSymbol.asClass.module.asModule).instance.getClass))
    println("== types")
    println(s(List(typeOf[Option[_]], typeOf[m.Color.Value], typeOf[Map[String, m.Money]], typeOf[m.Types.Alias].dealias).mkString("; ")))
    println(List(typeOf[m.Sub] <:< typeOf[m.Named], typeOf[List[Int]] <:< typeOf[Seq[Any]], typeOf[m.Named] <:< typeOf[m.Sub], typeOf[m.Types.Alias] =:= typeOf[Option[m.Money]], typeOf[m.Color.Value] <:< typeOf[Enumeration#Value]))
    println("== from metadata")
    val base = ClassMetaData("m.Named", isEntity = true, isTrait = true)
    val sub = ClassMetaData("m.Sub", isEntity = true)
    val trade = ClassMetaData("m.Trade", isEntity = true, parents = List(base), children = List(sub))
    val ci = List(trade, ClassMetaData("m.Money", isEmbeddable = true), ClassMetaData("m.Two", isEmbeddable = true), ClassMetaData("m.Ev", isEvent = true))
    for (c <- ci) info("meta " + c.fullClassName, ClassInfo.forMetaData(c))
    System.err.println(s"${(first - t0) / 1000000} ms for ${classes.size} classes")
  }
}
