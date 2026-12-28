# split.py core CORE_SRC | split.py deps DEPS_SRC: give each Scala 2 macro its Scala 3 definition, in a copy of the sources.
# In the migration these definitions belong in traits under version-specific folders; the signatures stay the same.
import re, sys
def edit(path, *subs):
    t = open(path).read()
    for a, b in subs:
        n = len(a.findall(t)) if isinstance(a, re.Pattern) else t.count(a)
        assert n == 1, (path, str(a)[:90], n)
        t = a.sub(lambda m: b, t) if isinstance(a, re.Pattern) else t.replace(a, b)
    open(path, 'w').write(t)
R = lambda s: re.compile(s, re.S)

if sys.argv[1] == 'deps':
  deps = sys.argv[2] + '/'
  edit(deps + 'breadcrumbs/scala/optimus/breadcrumbs/Breadcrumbs.scala',
    (R(r'  implicit def makeSourceLocation: BreadcrumbsSendLimit\.PublishLocation = macro sourceLocationMacroImpl.*?\n  }\n'),
     '  implicit inline def makeSourceLocation: BreadcrumbsSendLimit.PublishLocation = ${ optimus.breadcrumbs.SourceLocationMacro.impl }\n'))
  edit(deps + 'breadcrumbs/scala/optimus/breadcrumbs/Breadcrumbs.scala', (R(r'trait BreadcrumbRegistration \{.*$'), '''trait BreadcrumbRegistration {
  inline def withRegistration[T](inline interestedIn: ChainedID)(inline block: T): T =
    Breadcrumbs.registerInterest(interestedIn, BreadcrumbRegistrationMacro.trackingNodeID).deregister(block)
  inline def withRootRegistration[T](inline block: T): T =
    Breadcrumbs.registerInterest(BreadcrumbRegistrationMacro.trackingNodeID).deregister(block)
}
object BreadcrumbRegistration extends BreadcrumbRegistration
'''))
  edit(deps + 'utils/scala/optimus/utils/MiscUtils.scala',
    (R(r'  def codeString\[X\].*?(?=  object Endoish \{)'), '''  inline def codeString[X](inline x: X): (() => X, String) = ${ SourceCodeMacros.codeString[X]('x) }
  inline def codeBetweenComments(inline commentBefore: String, inline commentAfter: String): String =
    ${ SourceCodeMacros.codeBetweenComments('commentBefore, 'commentAfter) }

'''),
    ('def so[T](t: T): Option[T] = macro EndoishMacros.condOption[T]', 'inline def so[T](inline t: T): Option[T] = if (b) Some(t) else None'),
    ('def |>[U](f: T => U): U = macro EndoishMacros.pipeImpl[T, U]', 'inline def |>[U](inline f: T => U): U = f(t)'),
    ('def pipe[U](f: T => U): U = macro EndoishMacros.pipeImpl[T, U]', 'inline def pipe[U](inline f: T => U): U = f(t)'),
    ('def applyIf[U >: T](cond: Boolean)(f: T => U): U = macro EndoishMacros.applyIfCondImpl[T, U]', 'inline def applyIf[U >: T](inline cond: Boolean)(inline f: T => U): U = { val x = t; if (cond) f(x) else x }'),
    ('def applyOr[U >: T](cond: Boolean)(f: T => U)(g: T => U): U = macro EndoishMacros.applyOrCondImpl[T, U]', 'inline def applyOr[U >: T](inline cond: Boolean)(inline f: T => U)(inline g: T => U): U = { val x = t; if (cond) f(x) else g(x) }'),
    ('def applyIf[U >: T](cond: T => Boolean)(f: T => U): U = macro EndoishMacros.applyIfFuncImpl[T, U]', '@annotation.targetName("applyIfPredicate") inline def applyIf[U >: T](inline cond: T => Boolean)(inline f: T => U): U = { val x = t; if (cond(x)) f(x) else x }'),
    ('def :?:[B >: A](b: Option[B]): List[B] = macro EndoishMacros.prependIfNotNone[B]', '@annotation.targetName("prependIfDefined") inline def :?:[B >: A](b: Option[B]): List[B] = if (b.isDefined) b.get :: l else l'),
    ('def :?:[B >: A](b: B): List[B] = macro EndoishMacros.prependIfNotNull[B]', 'inline def :?:[B >: A](b: B): List[B] = if (b.asInstanceOf[AnyRef] ne null) b :: l else l'),
    (R(r'    object EndoishMacros \{.*?\n    }\n(?=  }\n)'), ''))
  edit(deps + 'utils/scala/optimus/utils/StringTyping.scala',
    ('import scala.reflect.macros.whitebox\n', ''), (R(r'  private def getString.*?\n  }\n'), ''),
    (R(r'  def methodFrameString\[X\]\(method: String\): String = macro .*?\n  }\n'), '  inline def methodFrameString[X](inline method: String): String = ${ StringTypingMacros.methodFrame[X](\'method) }\n'),
    (R(r'  def objectMethodFrameString\[X\]\(obj: X, method: String\): String = macro .*?\n  }\n'), '  inline def objectMethodFrameString[X](obj: X, inline method: String): String = ${ StringTypingMacros.objectMethodFrame[X](\'method) }\n'))
  edit(deps + 'utils/scala/optimus/utils/TypeClasses.scala',
    ('def opt[T](t: => T): Option[T] = macro TypeClasses.macros.BooleanOps_opt[T]', 'inline def opt[T](inline t: T): Option[T] = if (_value) Some(t) else None'),
    (R(r'object TypeClasses extends TypeClasses \{.*?\n}\n'), 'object TypeClasses extends TypeClasses\n'))
  for p in ('utils/scala/optimus/utils/MiscUtils.scala', 'breadcrumbs/scala/optimus/breadcrumbs/Breadcrumbs.scala'):
    t = open(deps + p).read(); t, n = re.subn(r'(?m)^ *import scala\.reflect\.macros.*\n', '', t); open(deps + p, 'w').write(t)
  # dotc reports a use of the method at its own definition when it overrides another
  edit(deps + 'collections/scala-2.13/optimus/collection/OSeq.scala', (R(r'  @compileTimeOnly\([^\n]*\n'), ''))
  sys.exit()

core = sys.argv[2] + '/scala/optimus/'
PF = 'optimus.platform.internal.PartialFunctionMacro.toOpf'
edit(core + 'platform/Async.scala',
  ('  def collect[B](pf: PartialFunction[A, B]): Option[B] =\n    macro optimus.platform.internal.PartialFunctionMacro.collectTransformOpt[A, B]',
   f'  inline def collect[B](inline pf: PartialFunction[A, B]): Option[B] = collectPF[B]({PF}[A, B](pf))'),
  ('  def collect[B, That](pf: PartialFunction[A, B])(implicit cbf: BuildFrom[CC, B, That]): That =\n    macro PartialFunctionMacro.collectTransform[CC, A, B, That]',
   f'  inline def collect[B, That](inline pf: PartialFunction[A, B])(implicit cbf: BuildFrom[CC, B, That]): That =\n    collectPF[B, That]({PF}[A, B](pf))(cbf)'),
  ('  def collectFirst[B](pf: PartialFunction[A, B]): Option[B] =\n    macro PartialFunctionMacro.collectFirstTransform[CC, A, B]',
   f'  inline def collectFirst[B](inline pf: PartialFunction[A, B]): Option[B] = collectFirstPF[B]({PF}[A, B](pf))'))
# -Ycheck:all wrongly rejects this class, see ycheck/PrivateInner.scala
edit(core + 'graph/experimental/ExperimentalAsyncIterator2.scala', ('private class BarrierNode', 'class BarrierNode'))
rec = lambda name, u, r, m: (R(r'  def ' + name + r'\[U >: T\]\(pf: PartialFunction\[Throwable, ' + re.escape(u) + r'\]\): [^\n]*=\n    macro [^\n]*'),
   f'  inline def {name}[U >: T](inline pf: PartialFunction[Throwable, {u}]): {r} =\n    this.asInstanceOf[NodeTryImpl[T]].{m}[U]({PF}[Throwable, {u}](pf))')
edit(core + 'platform/NodeResult.scala', rec('apply', 'U', 'U', 'recoverAndGetPF'), rec('getOrRecover', 'U', 'U', 'recoverAndGetPF'),
  rec('recover', 'U', 'NodeTry[U]', 'recoverPF'), rec('recoverWith', 'NodeTry[U]', 'NodeTry[U]', 'recoverWithPF'))
edit(core + 'platform/AdvancedUtils.scala',
  ('import optimus.utils.AdvancedUtilsMacros\n', ''),
  ('  final def timed[T](f: T): (Long, T) = macro AdvancedUtilsMacros.timedImpl',
   '  inline def timed[T](inline f: T): (Long, T) = {\n    val startTime = OGTrace.nanoTime()\n    val result = f\n    timedValueSink(startTime, result)\n  }'),
  (R(r'  def traceLatency\[T\]\(log: Logger, action: => String\)\(f: => T\): T =\n    macro [^\n]*'),
   '  inline def traceLatency[T](log: Logger, inline action: String)(inline f: T): T = {\n    val r = timed(f)\n    doLog(log, r._1, action, 50_000_000L, 100_000_000L)\n    r._2\n  }'),
  (R(r'  def traceLatency\[T\]\(log: Logger, action: => String, infoThreshold: Duration, warnThreshold: Duration\)\(f: => T\): T =\n    macro [^\n]*'),
   '  inline def traceLatency[T](log: Logger, inline action: String, inline infoThreshold: Duration, inline warnThreshold: Duration)(inline f: T): T = {\n    val r = timed(f)\n    doLog(log, r._1, action, infoThreshold.toNanos, warnThreshold.toNanos)\n    r._2\n  }'))
p = core + 'platform/NodeFunction.scala'; t = open(p).read()
t, n = re.subn(r'  def (apply\d)\[([^\]]*)\]\(\s*f: ([^\n]*)\): (NodeFunction\d\[[^\n]*\]) =\n    macro asNode\.applyNImpl', r'  inline def \1[\2](inline f: \3): \4 = apply(f)', t); assert n >= 2, n
t, n = re.subn(r'  def applyNImpl\(.*?\n  }\n', '', t, count=1, flags=re.S); assert n == 1
assert 'macro ' not in re.sub(r'//.*|/\*.*?\*/', '', t, flags=re.S), re.findall(r'.*macro .*', t)
open(p, 'w').write(t)
edit(core + 'platform/relational/tree/TypeInfo.scala',
  ('  implicit def summon[T]: TypeInfo[T] = macro SummonMacro.summonMacro[T]\n', ''),
  (R(r'  final class SummonMacro\(.*?\n}\n\nobject TypeInfoCache'), '}\n\nobject TypeInfoCache'))
t = open(core + 'platform/relational/tree/TypeInfo.scala').read()
t, n = re.subn(r'(?m)^(?:private\[\w+\] )?object TypeInfo( extends [^{]*)?[ ]*\{', lambda m: 'object TypeInfo' + (m.group(1).rstrip() + ' with' if m.group(1) else ' extends') + ' TypeInfoMaterializer {', t); assert n == 1, n
t = re.sub(r'(?m)^ *import scala\.reflect\.macros.*\n', '', t); open(core + 'platform/relational/tree/TypeInfo.scala', 'w').write(t)
edit(core + 'platform/relational/tree/package.scala', ('import optimus.platform.relational.tree.TypeInfo.SummonMacro\n', ''), (R(r'def typeInfo\[T\]: TypeInfo\[T\] = macro SummonMacro\.summonMacro\[T\]'), 'inline def typeInfo[T]: TypeInfo[T] = ${ SummonMacro.impl[T] }'))
edit(core + 'platform/relational/tree/MethodPosition.scala',
  ('import optimus.utils.MacroUtils.relativeSourcePath\n', ''), ('import scala.reflect.macros.whitebox.Context\n', ''),
  (R(r'  implicit def position: MethodPosition = macro positionImpl.*?\n  }\n'),
   '  implicit inline def position: MethodPosition = ${ MethodPositionMacro.impl }\n'))
edit(core + 'platform/pickling/PicklingMacros.scala', (R(r'  import scala\.reflect\.macros.*?\n}\s*$'), '''
  inline def findPickler[T](inline t: T): Pickler[T] = ${ FindPicklerMacro.impl[T] }
}
'''), ('import optimus.graph.PicklingMacroUtils\n', ''))
edit(core + 'graph/diagnostics/ProfileUtil.scala',
  (R(r'import scala\.reflect\.macros.*?typecheckAndValidate\n'), 'import optimus.graph.diagnostics.gridprofiler.GridProfiler\nimport optimus.platform.AdvancedUtils\n'),
  ('def profileTimeAndCount[T](key: String)(block: T): ProfilerResult[T] = macro ProfileUtilMacros.profileTimeAndCountImpl',
   'inline def profileTimeAndCount[T](key: String)(inline block: T): ProfilerResult[T] =\n    GridProfiler.profiled(scope = java.util.UUID.randomUUID().toString) { recordTimeAndCount(key)(block) }'),
  ('def recordTimeAndCount[T](key: String)(block: T): T = macro ProfileUtilMacros.recordTimeAndCountImpl',
   'inline def recordTimeAndCount[T](key: String)(inline block: T): T = {\n    val r = AdvancedUtils.timed(block)\n    GridProfiler.recordCustomCounter(key, GridProfiler.TimeAndCount(r._1, 1))\n    r._2\n  }'),
  (R(r'\nprivate class ProfileUtilMacros.*$'), ''))
edit(core + 'platform/pickling/PicklingReflectionUtils.scala',   # a cast to scala-reflect's internal types, which the shim does not have
  ('    import scala.reflect.internal.{Types => ITypes}\n', ''), ('    val internalType = tpe.asInstanceOf[ITypes#Type].underlying\n    internalType.asInstanceOf[Type]', '    tpe.underlying'))
