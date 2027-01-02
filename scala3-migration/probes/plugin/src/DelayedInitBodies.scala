package probe

import dotty.tools.dotc.*
import ast.tpd
import core.*, Contexts.*, StdNames.*, Symbols.*, Types.*, Flags.*, Decorators.*, Constants.*
import DenotTransformers.IdentityDenotTransformer
import plugins.PluginPhase
import transform.Constructors

/** Passes the body of a class that extends DelayedInit to its delayedInit method, as Scala 2 does. Scala 3 accepts such classes, but runs the
 *  body in the constructor: for an app, before main has parsed the arguments and set up the graph.
 *  Runs between constructors, which gathers the body in one place, and lambdaLift, which lets the closure use the constructor's parameters. */
class DelayedInitBodies extends PluginPhase, IdentityDenotTransformer:
  self =>
  import tpd.*
  val phaseName = "optimus_delayedinit"
  override val runsAfter = Set(Constructors.name)
  override val runsBefore = Set("lambdaLift")
  override def changesMembers = true

  override def transformTemplate(t: Template)(using Context): Tree =
    val cls = ctx.owner.asClass
    val delayed = getClassIfDefined("scala.DelayedInit")
    if !delayed.exists || cls.is(Trait) || !cls.derivesFrom(delayed) then t else t.constr.rhs match
      case Block(stats, result) =>
        // Trait initializers come after the call to the superclass and run before the body, as in Scala 2.
        val last = stats.lastIndexWhere {
          case Apply(f, _) => f.symbol.isClassConstructor && f.symbol.owner != cls || f.symbol.name == nme.TRAIT_CONSTRUCTOR
          case _ => false
        }
        val (before, body) = stats.splitAt(last + 1)
        val fence = requiredModule("scala.runtime.Statics").requiredMethod("releaseFence")
        if body.forall(s => s.symbol == fence || s.isInstanceOf[Literal]) then t
        else
          val constr = t.constr.symbol
          body.foreach(_.foreachSubTree {
            case Assign(f, _) if f.symbol.owner == cls && !f.symbol.is(Mutable) =>
              // A final field can only be set in a constructor.
              f.symbol.copySymDenotation(initFlags = f.symbol.flags | Mutable).installAfter(self)
            case _ =>
          })
          val fun = newAnonFun(constr, MethodType(Nil, Nil, defn.ObjectType), coord = body.head.span)
          val closure = Closure(fun, _ => Block(body.map(_.changeOwnerAfter(constr, fun, self)), nullLiteral), targetType = defn.FunctionType(0).classSymbol.typeRef)
          val call = This(cls).select(delayed.requiredMethod("delayedInit")).appliedTo(closure).withSpan(body.head.span)
          cpy.Template(t)(constr = cpy.DefDef(t.constr)(rhs = Block(before :+ call, result)))
      case _ => t
