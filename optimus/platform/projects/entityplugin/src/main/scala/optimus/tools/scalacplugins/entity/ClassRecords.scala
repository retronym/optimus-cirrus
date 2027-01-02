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
package optimus.tools.scalacplugins.entity

/**
 * Records on each stored entity, event and embeddable what storage would otherwise ask of Scala reflection. The format is
 * described in optimus.platform.pickling.ClassDesc. The Scala 3 plugin has to write the same text.
 */
trait ClassRecords { this: TypedUtils =>
  import global._
  import definitions._

  private lazy val ClassRecordAnnotation =
    rootMirror.getRequiredClass("optimus.platform.annotations.internal.ClassRecord")
  private lazy val EnumerationClass = rootMirror.getRequiredClass("scala.Enumeration")
  private lazy val EnumerationValueClass = getMember(EnumerationClass, TypeName("Value")).asClass

  private lazy val classAnnotations = List(EntityAnnotation, EventAnnotation, EmbeddableAnnotation, StoredAnnotation)
  private lazy val memberAnnotations = List(KeyAnnotation, IndexedAnnotation, ProjectedAnnotation)

  private def isRecorded(sym: Symbol) =
    isStoredEntity(sym) || sym.hasAnnotation(EventAnnotation) || sym.hasAnnotation(EmbeddableAnnotation)

  // The types of the source, but with the stored members that the plugin has made
  protected def addClassRecord(cls: Symbol): Unit = if (isRecorded(cls)) {
    val record = exitingPickler {
      val kind =
        if (cls.hasAnnotation(EntityAnnotation)) "entity"
        else if (cls.hasAnnotation(EventAnnotation)) "event"
        else "embeddable"
      val describe = new Describe(cls.typeParams)
      val members = if (kind == "embeddable") constructorParameters(cls, describe) else properties(cls, describe)
      val parents = cls.info.parents.filter(_.baseClasses.exists(isRecorded)).map(describe(_))
      val self = describe(cls.tpe)
      val head = if (self == fileName(cls)) kind else s"$kind:$self"
      (head :: annotationsOf(cls, classAnnotations)).mkString(" ") :: parents.mkString(" ") :: members
    }
    val strings = record.map(s => LiteralAnnotArg(Constant(s)): ClassfileAnnotArg).toArray
    addIfMissing(cls, ClassRecordAnnotation, List(nme.value -> ArrayAnnotArg(strings)))
  }

  // In source order, because the order of a scope can change with the other files of the compilation
  private def properties(cls: Symbol, describe: Describe): List[String] = {
    val candidates = cls.info.decls.toList.filter(s => s.isTerm && !s.isSynthetic && s.info.paramss.flatten.isEmpty)
    candidates.sortBy(_.pos.pointOrElse(-1)).flatMap { s =>
      def member(role: String) = List(this.member(s, role, s.info, describe))
      if (s.name.startsWith("backed$")) Nil // The plugin made it for a @backed def, which says the same
      else if (s.hasAnnotation(BackedAnnotation)) member("b")
      else if (s.hasAnnotation(StoredAnnotation)) member("s")
      else if (s.hasAnnotation(KeyAnnotation)) member("c")
      else Nil
    }
  }

  private def constructorParameters(cls: Symbol, describe: Describe): List[String] =
    if (cls.isTrait || cls.isModuleClass) Nil
    else {
      def getter(p: Symbol) = cls.info.decl(p.name).filter(_.isGetter)
      val first :: others = cls.primaryConstructor.info.paramss
      first.map(p => member(getter(p).orElse(p), "s", p.info, describe)) :::
        others.flatten.map(getter).filter(_ != NoSymbol).map(g => member(g, "x", g.info, describe))
    }

  private def member(sym: Symbol, role: String, tpe: Type, describe: Describe): String = {
    // The plugin has replaced this argument of @stored
    val childToParent =
      if (sym.hasAnnotation(C2PAnnotation)) List(s"${StoredAnnotation.fullName}(childToParent=true)") else Nil
    val annotations = annotationsOf(sym, memberAnnotations) ::: childToParent
    (sym.name.dropLocal.encoded :: role :: describe(tpe.finalResultType) :: annotations).mkString(" ")
  }

  private def annotationsOf(sym: Symbol, of: List[Symbol]): List[String] =
    of.flatMap(sym.getAnnotation(_)).map { a =>
      val args = a.assocs.collect { case (name, LiteralAnnotArg(Constant(v @ (_: Boolean | _: Int)))) => s"$name=$v" }
      a.symbol.fullName + (if (args.isEmpty) "" else args.sorted.mkString("(", ",", ")"))
    }

  /** Writes what TypeDesc.of in core finds by reflection. */
  private class Describe(typeParams: List[Symbol]) {
    def apply(tpe: Type): String = describe(tpe, Nil, existential = false)

    private def describe(tpe: Type, within: List[Symbol], existential: Boolean): String = tpe.dealiasWiden match {
      case t @ RefinedType(parents, _) =>
        s"&${className(t.erasure.typeSymbol)}${parents.map(describe(_, within, existential = false)).mkString("(", ",", ")")}"
      case ExistentialType(_, underlying) => describe(underlying, within, existential = true)
      case t =>
        val symbol = t.typeSymbol
        symbol.info match {
          case TypeBounds(_, high) if within.contains(symbol) => s"_|${fileName(high.erasure.typeSymbol)}"
          case TypeBounds(low, high) =>
            def bound(b: Type) = describe(b, symbol :: within, existential = false)
            val bounds = s"_(${bound(low)},${bound(high)})"
            val index = typeParams.indexOf(symbol)
            if (index >= 0) s"#$index($bounds)" else bounds
          case _ =>
            val args = t.typeArgs.map(describe(_, within, existential = false))
            val applied = className(symbol) + (if (args.isEmpty) "" else args.mkString("[", ",", "]"))
            val form = formOf(t)
            (if (existential && form.isEmpty) "~" else "") + applied + form
        }
    }

    private def formOf(tpe: Type): String = tpe match {
      case TypeRef(prefix, _, _)
          if tpe.typeSymbol.isNonBottomSubClass(EnumerationValueClass) && prefix.baseClasses.contains(
            EnumerationClass) =>
        s"=${className(prefix.widen.typeSymbol)}"
      case _ if tpe.typeSymbol.isDerivedValueClass => s"^${tpe.erasure.typeSymbol.fullName}"
      case _                                       => ""
    }
  }

  private def className(cls: Symbol): String = {
    val name = cls.fullName
    val file = fileName(cls)
    if (file == name || hasNoClassFile(cls)) name else s"$name|$file"
  }
  private def fileName(cls: Symbol): String = exitingFlatten(cls.javaClassName)
  private def hasNoClassFile(cls: Symbol) =
    cls == AnyClass || cls == AnyValClass || cls == NothingClass || cls == NullClass || cls == ArrayClass ||
      isPrimitiveValueClass(cls)
}
