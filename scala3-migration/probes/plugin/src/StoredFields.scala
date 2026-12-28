package probe

import dotty.tools.dotc.*
import ast.tpd
import core.*, Contexts.*, Names.*, StdNames.*, Symbols.*, Types.*, Flags.*, Decorators.*, Constants.*
import DenotTransformers.DenotTransformer
import Annotations.Annotation, NameOps.*

/** The layout that the agent and DAL pickling expect of an entity or event. The field of a stored val foo is called foo$impl. If it can
 *  refer to an entity, it holds a reference until someone asks for the value, so it is an Object that is read through PluginHelpers.
 *  This comes last, as dotc has made fields and accessors by then. */
class StoredFields(nodes: Nodes):
  import tpd.*, nodes.*
  private val entities = new OptimusEntities(nodes)

  def transform(t: Template, cls: ClassSymbol)(using Context, DenotTransformer): Template =
    val decls = cls.info.decls.toList
    /** The val behind a field, which a trait may have declared. */
    def origin(f: Symbol): Option[Symbol] = atPhase(ctx.base.typerPhase.next) {
      def find(c: Symbol) = c.info.decls.toList.find(s => s.isTerm && s.name.unexpandedName.toString == f.name.unexpandedName.toString && !s.is(Deferred) && (isStoredNode(s) || isStoredVal(s)))
      cls.baseClasses.takeWhile(c => c == cls || c.is(Trait) || !isEntityOrEvent(c)).filter(c => c == cls || c.is(Trait)).filter(isEntityOrEvent).flatMap(find).headOption
        .filter(s => entities.isPropertyVal(s) || isStoredNode(s))
    }
    val vals = decls.filter(s => s.isTerm && !s.is(Method) && !s.hasAnnotation(defn.ScalaStaticAnnot)).flatMap(f => origin(f).map(f -> _))
    if vals.isEmpty then t
    else
      val span = t.span.focus
      def method(name: String, inherited: Boolean) = decls.find(s => s.is(Method) && s.name.mangledString == name && s.info.paramInfoss.flatten.isEmpty)
      class LazyVal(val field: Symbol, val value: Symbol):
        val name = field.name.mangledString
        val tpe = field.info.widenExpr
        val handle = static(name + "$vh", requiredClass("java.lang.invoke.VarHandle").typeRef)
        val info = atPhase(ctx.base.typerPhase.next)(entities.infoOf(value)).getOrElse(NoSymbol)
        def resolve(f: String, self: Tree) = helpers.select(f.toTermName)
          .appliedTo(self, ref(handle), ref(info.owner.sourceModule).select(info).ensureApplied)
        val bodies: Map[Symbol, Tree] =
          List("" -> "resolveRef", "$impl" -> "resolveRef", "$newNode" -> "resolveRefNewNode", "$queued" -> "resolveRefQueued").flatMap { (suffix, f) =>
            def inherited = Option.when(suffix.startsWith("$") && suffix != "$impl")(
              newSymbol(cls, (name + suffix).toTermName, Method | Synthetic | Override, value.owner.info.decl((value.name.toString + suffix).toTermName).symbol.info).entered)
            val m = method(name + suffix, false).orElse(inherited)
            m.map(m => m -> (if suffix.isEmpty || suffix == "$impl" then resolve(f, This(cls)).cast(tpe) else resolve(f, This(cls))))
          }.toMap
      def helpers = ref(requiredModule("optimus.platform.PluginHelpers"))
      def static(n: String, tp: Type) =
        val s = newSymbol(cls, n.toTermName, Private | Synthetic | Final, tp).entered
        s.addAnnotation(Annotation(defn.ScalaStaticAnnot, span))
        s

      val (lazies, eager) = vals.partition((_, v) => isLazyVal(v))
      val lazyVals = lazies.map((f, v) => new LazyVal(f, v))
      for (f, _) <- eager do rename(f, f.info)
      for v <- lazyVals do
        rename(v.field, defn.ObjectType, Mutable, Annotation(defn.VolatileAnnot, v.field.span) :: Nil)
        // Otherwise the generic signature of the field gives the type of its getter.
        ctx.base.mixinPhase.asInstanceOf[dotty.tools.dotc.transform.Mixin].mixinGenericInfos(v.field) = defn.ObjectType
      val readers = vals.flatMap((f, _) => method(f.name.mangledString, false).map(_ -> f)).toMap
      val bodies = lazyVals.flatMap(_.bodies).toMap
      val byField = lazyVals.map(v => v.field -> v).toMap
      val byImpl = lazyVals.flatMap(v => v.bodies.keys.find(_.name.mangledString.endsWith("$impl")).map(_ -> v)).toMap

      /** Equality of entities that are not stored compares the arguments they were created with, without the graph. */
      val identity = new TreeMap:
        override def transform(t: Tree)(using Context) = t match
          case Apply(s @ Select(q, _), Nil) if byImpl.contains(s.symbol) =>
            helpers.select("safeResult".toTermName).appliedTo(q, ref(byImpl(s.symbol).handle)).cast(t.tpe)
          case _ => super.transform(t)
      val reads = new TreeMap:
        override def transform(t: Tree)(using Context) = t match
          case Assign(l, r) => cpy.Assign(t)(l, transform(r))
          case r: RefTree if byField.contains(r.symbol) =>
            byField(r.symbol).resolve("resolveRef", r match { case Select(q, _) => transform(q); case _ => This(cls) }).cast(r.tpe.widen)
          case _ => super.transform(t)
      val body = t.body.map {
        case d: DefDef if bodies.contains(d.symbol) => cpy.DefDef(d)(rhs = bodies(d.symbol).withSpan(d.span))
        case d: DefDef if implOf(d.symbol).exists(n => vals.exists(_._2.name.mangledString == n)) =>
          val field = vals.find(_._2.name.mangledString == implOf(d.symbol).get).get._1
          cpy.DefDef(d)(rhs = This(cls).select(field).withSpan(d.span))
        case d: DefDef if d.symbol.is(Synthetic) && Set("argsHash", "argsEquals")(d.name.toString) => identity.transform(d)
        case d: ValDef if byField.contains(d.symbol) => cpy.ValDef(d)(tpt = TypeTree(defn.ObjectType))
        case d => if lazyVals.isEmpty then d else reads.transform(d)
      }
      val added = bodies.toList.filter((s, _) => !t.body.exists(_.symbol == s)).map((s, b) => DefDef(s.asTerm, b).withSpan(span))
      if lazyVals.isEmpty then cpy.Template(t)(body = body)
      else
        val handles = lazyVals.map(v => ValDef(v.handle.asTerm).withSpan(span))
        val lookup = ref(requiredModule("java.lang.invoke.MethodHandles")).select("lookup".toTermName).appliedToNone
        val inits = lazyVals.map(v => Assign(ref(v.handle), lookup.select("findVarHandle".toTermName)
          .appliedTo(clsOf(cls.typeRef), Literal(Constant(v.name + "$impl")), clsOf(defn.ObjectType))))
        val rest = body.map {
          case d: DefDef if d.symbol.name == nme.STATIC_CONSTRUCTOR => cpy.DefDef(d)(rhs = Block(inits, d.rhs))
          case d => d
        }
        val clinit = if rest.exists(_.symbol.name == nme.STATIC_CONSTRUCTOR) then Nil else
          val s = newSymbol(cls, nme.STATIC_CONSTRUCTOR, Synthetic | Method | Private, MethodType(Nil, defn.UnitType)).entered
          s.addAnnotation(Annotation(defn.ScalaStaticAnnot, span))
          DefDef(s, Block(inits, unitLiteral)).withSpan(span) :: Nil
        cpy.Template(t)(body = handles ++ clinit ++ rest ++ added)

  private def implOf(s: Symbol)(using Context): Option[String] =
    Option.when(s.is(Synthetic) && s.name.toString.endsWith("$impl"))(s.name.mangledString.stripSuffix("$impl"))

  private def rename(f: Symbol, tp: Type, flags: FlagSet = EmptyFlags, annotations: List[Annotation] = Nil)(using Context, DenotTransformer): Unit =
    f.copySymDenotation(name = (f.name.mangledString + "$impl").toTermName, info = tp, initFlags = f.flags | flags, annotations = annotations ++ f.annotations).installAfter(summon[DenotTransformer])
