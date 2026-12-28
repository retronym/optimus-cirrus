package probe

import dotty.tools.dotc.*
import core.*, Contexts.*, Decorators.*, Symbols.*, Types.*, Flags.*, Constants.*
import Annotations.*
import optimus.tools.scalacplugins.entity.reporter.OptimusErrors.*
import Alarms.alarm

/** The files in which the entity plugin lists the entities and embeddables of a module, their fields with personal data, and the
 *  owners and catalogues that @meta gives. Core uses them to find the subtypes of a type, and data catalogues read them.
 *  An incremental compile keeps the entries of the classes that it does not compile and that still exist. */
class MetadataFiles(nodes: Nodes):
  import ast.tpd.*, nodes.*
  private case class Entry(name: String, json: String):
    /** The class that the entry is about. The entry of a package belongs to its package object. */
    def cls: String = if name.endsWith(".") then name + "package" else name.stripSuffix(InheritedMeta)
  private val InheritedMeta = "###"
  private val files = List("entity", "stored", "embeddable", "event", "meta").map(_ -> collection.mutable.Set[Entry]()).toMap
  private val compiled = collection.mutable.Set[String]()

  private def str(s: String) = "\"" + s.flatMap { case '"' => "\\\""; case '\\' => "\\\\"; case '\n' => "\\n"; case c => c.toString } + "\""
  private def strs(l: List[String]) = l.map(str).mkString("[", ", ", "]")
  private def obj(fields: (String, String)*) = fields.map((k, v) => s"  ${str(k)}: $v").mkString("{\n", ",\n", "\n}")
  private def annot(s: Symbol, name: String)(using Context) = s.annotations.find(_.symbol.fullName.toString == name)

  def add(cls: ClassSymbol, template: Template)(using Context): Unit =
    compiled += binary(cls)
    val embeddable = isEmbeddable(cls)
    val meta = annot(cls, "optimus.platform.meta")
    // dotc adds a Mirror to the companions of case classes and to case objects.
    val parents = cls.info.parents.map(_.classSymbol).filter(!_.fullName.toString.startsWith("scala.deriving.Mirror"))
    val names = "fullClassName" -> str(binary(cls)) :: "packageName" -> str(cls.enclosingPackageClass.fullName.toString) :: Nil
    def flags(fs: (String, Boolean)*) = fs.toList.collect { case (n, true) => n -> "true" }
    val shape = flags("isTrait" -> cls.is(Trait), "isObject" -> cls.is(ModuleClass), "isStorable" -> isStored(cls))
    def parentNames(ps: List[Symbol]) = Option.when(ps.nonEmpty)("parentNames" -> strs(ps.map(binary))).toList
    def put(file: String, e: Entry) = files(file) += e
    def putMeta(name: String, more: List[(String, String)]) =
      put("meta", Entry(name, obj("fullClassName" -> str(name) :: names.tail ++ more*)))

    if isEntityOrEvent(cls) || embeddable || meta.isDefined then
      // A parameter that only goes to the constructor of the parent is no field, except in a stored entity.
      def isField(s: Symbol) = !s.isAllOf(PrivateLocal | ParamAccessor) || isStored(cls) || template.body.exists(_.existsSubTree(t => t.isInstanceOf[RefTree] && t.symbol == s))
      val pii = if embeddable then piiFields(cls, nested = false) else if isEntity(cls) then piiFields(cls, nested = true).filter(p => isField(p.field)) else Nil
      def entry(ps: List[Symbol]) = Entry(binary(cls), obj(names ++ shape ++ flags("isAbstract" -> (!embeddable && cls.isOneOf(Trait | Abstract))) ++ version(cls)
        ++ parentNames(ps) ++ Option.when(pii.nonEmpty)("piiElements" -> pii.map(_.json).mkString("[", ", ", "]"))*))
      if embeddable then put("embeddable", entry(parents.partition(_.name.toString != "Embeddable") match { case (a, b) => a ++ b }))
      else put(if isEntity(cls) then "entity" else "event", entry(parents))
      if isEntity(cls) && isStored(cls) then put("stored", entry(parents.filter(isStored)))
      if isStored(cls) then
        def catalogue(name: String, a: Annotation) =
          putMeta(name, metaFields(a, cls, forPackage = false) ++ flags("isEntity" -> isEntity(cls)) ++ shape ++ parentNames(parents))
        meta match
          case Some(a) => catalogue(binary(cls), a)
          case None if isEntity(cls) =>
            parents.find(isStored).flatMap(_ => parents.find(p => isStored(p) && annot(p, "optimus.platform.meta").isDefined))
              .foreach(p => catalogue(binary(cls) + InheritedMeta, annot(p, "optimus.platform.meta").get))
          case _ =>
    // Scala has no annotations on package objects, so a member carries the annotation of the package.
    if cls.isPackageObject then
      cls.info.decls.toList.filter(!_.isClass).find(s => !s.is(Module) && annot(s, "optimus.platform.meta").isDefined).foreach(s =>
        putMeta(cls.enclosingPackageClass.fullName.toString + ".", metaFields(annot(s, "optimus.platform.meta").get, s, forPackage = true)))

  private def version(cls: Symbol)(using Context) =
    annot(cls, "optimus.platform.entity").toList.flatMap(_.arguments.collect {
      case NamedArg(n, Literal(Constant(v: Int))) if n.toString == "schemaVersion" => v
      case Literal(Constant(v: Int)) => v
    }).flatMap(v => Option.when(v != 0)("slotNumber" -> v.toString) ++ Some("explicitSlotNumber" -> "true"))

  private case class Pii(field: Symbol, name: String, cls: String, categories: List[String]):
    def json = s"{${str("name")}: ${str(name)}, ${str("fullyQualifiedName")}: ${str(cls)}, ${str("dataSubjectCategories")}: ${strs(categories)}}"

  /** The fields with personal data that a class declares, also those within embeddables if `nested`. A trait lists none. */
  private def piiFields(cls: Symbol, nested: Boolean, prefix: String = "", outer: Set[Symbol] = Set.empty)(using Context): List[Pii] =
    val element = getClassIfDefined("optimus.datatype.PIIElement")
    val category = getClassIfDefined("optimus.datatype.Classification.DataSubjectCategory")
    def pii(field: Symbol, tp: Type) = Pii(field, prefix + field.name, tp.classSymbol.fullName.toString,
      tp.argInfos.headOption.filterNot(_.isInstanceOf[TypeBounds]).toList.flatMap(_.baseClasses).filter(c => !c.is(Trait) && c.derivesFrom(category)).map(_.name.toString))
    if !element.exists || cls.is(Trait) then Nil
    else (cls.info.decls.toList ++ traitFields(cls)).reverse.filter(s => s.isTerm && !s.is(Module)).flatMap { s =>
      val tp = cls.thisType.memberInfo(s).widenExpr.dealias
      if !s.is(Method) && tp.derivesFrom(element) then pii(s, tp) :: Nil
      else if !nested then Nil
      else if !s.is(Method) && tp.classSymbol == defn.OptionClass && tp.argInfos.head.derivesFrom(element) then pii(s, tp.argInfos.head.dealias) :: Nil
      else annot(s, "optimus.datatype.datacatalog.fieldMeta") match
        case Some(a) => a.arguments.flatMap(classifications).map(c => pii(s, c))
        case None if !s.is(Method) && isEmbeddable(tp.classSymbol) && !outer(tp.classSymbol) =>
          piiFields(tp.classSymbol, nested, s"$prefix${s.name}.", outer + tp.classSymbol).map(_.copy(field = s))
        case _ => Nil
    }
  /** The fields that a class gets from its traits: those with a value that nothing overrides. */
  private def traitFields(cls: Symbol)(using Context): List[Symbol] =
    cls.asClass.mixins.reverse.flatMap(_.info.decls.toList.filter(s =>
      s.isTerm && !s.isOneOf(Method | Module | Deferred | Lazy) && (s.is(Private) || s.matchingMember(cls.thisType) == s)))
  private def classifications(arg: Tree)(using Context): List[Type] =
    val c = getClassIfDefined("optimus.datatype.FieldPiiClassification")
    if arg.tpe.widen.derivesFrom(c) then arg.tpe.widen.dealias :: Nil
    else arg match
      case Apply(_, as) => as.flatMap(classifications)
      case SeqLiteral(es, _) => es.flatMap(classifications)
      case Typed(e, _) => classifications(e)
      case NamedArg(_, e) => classifications(e)
      case _ => Nil

  /** The names that a @meta annotation gives. `on` is what it annotates. */
  private def metaFields(a: Annotation, on: Symbol, forPackage: Boolean)(using Context): List[(String, String)] =
    // The parameter that a type of argument is for, and whether the argument must come from another package.
    val kinds = List(("optimus.platform.OwnershipMetadata", "owner", true), ("optimus.platform.DalMetadata", "catalogClass", true),
      ("optimus.platform.catalog.Controls", "controlClass", false), ("optimus.platform.catalog.UpstreamDatasets", "upstreamDatasetClass", false))
    val args = a.arguments.map { case NamedArg(_, t) => t; case t => t }.filter { case Literal(Constant(null)) => false; case _ => true }
    val found = args.flatMap {
      case Literal(Constant(s: String)) => Some("description" -> s)
      case t =>
        val m = t.symbol
        kinds.find((c, _, _) => t.tpe.derivesFrom(getClassIfDefined(c))) match
          case Some((_, k, elsewhere)) if m.is(Module) && (!elsewhere || m.owner.is(Package) && !on.ownersIterator.contains(m.owner)) => Some(k -> m.fullName.toString)
          case _ => alarm(INCORRECT_META_FIELDS(m.fullName.toString), t.srcPos); None
    }.toMap
    val objects = args.filter(_.symbol.exists)
    val owner = objects.exists(_.tpe.derivesFrom(getClassIfDefined("optimus.platform.OwnershipMetadata")))
    if forPackage && !owner then alarm(INCORRECT_PACKAGE_META_DEFINITION(on.fullName.toString), on.srcPos)
    if !forPackage && owner && objects.sizeIs == 1 then alarm(OWNER_ONLY_META_DEFINITION(on.fullName.toString), on.srcPos)
    List("owner", "catalogClass").map(k => k -> str(found.getOrElse(k, "")))
      ++ List("controlClass", "description", "upstreamDatasetClass").flatMap(k => found.get(k).map(v => k -> str(v)))

  def write()(using Context): Unit =
    val dir = ctx.settings.outputDir.value
    def exists(cls: String) =
      val path = cls.split('.')
      val pkg = path.init.foldLeft(dir)((d, n) => if d == null then null else d.lookupName(n, directory = true))
      pkg != null && pkg.lookupName(path.last + ".class", directory = false) != null
    for (file, entries) <- files do
      val old = dir.lookupName(file + ".json", directory = false)
      val previous = if old == null then Nil else objects(String(old.toByteArray, "UTF-8")).flatMap(e =>
        "\"fullClassName\": *\"([^\"]*)\"".r.findFirstMatchIn(e).map(m => Entry(m.group(1), e)))
      val all = previous.filter(e => !compiled(e.cls) && exists(e.cls)) ++ entries
      if all.nonEmpty || previous.nonEmpty then
        val out = dir.fileNamed(file + ".json").output
        try out.write(all.sortBy(_.name).map(_.json).mkString("[", ", ", "]").getBytes("UTF-8")) finally out.close()
      entries.clear()
    compiled.clear()

  /** The texts of the objects in a JSON array. */
  private def objects(json: String): List[String] =
    val out = List.newBuilder[String]
    var depth, start, i = 0
    var quoted = false
    while i < json.length do
      json(i) match
        case '\\' => i += 1
        case '"' => quoted = !quoted
        case '{' if !quoted => { if depth == 0 then start = i }; depth += 1
        case '}' if !quoted => depth -= 1; if depth == 0 then out += json.substring(start, i + 1)
        case _ =>
      i += 1
    out.result()

  private def binary(s: Symbol)(using Context) =
    val pkg = s.enclosingPackageClass
    (if pkg.isEmptyPackage then "" else pkg.fullName.mangledString + ".") + s.asClass.flatName.mangledString
