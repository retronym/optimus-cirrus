# split.py SRC: give the macros of Query and its companions their Scala 3 definitions, in a copy of priql's sources.
# In the migration these definitions belong in traits under version-specific folders; the signatures stay the same.
import re, sys
root = sys.argv[1] + '/scala/optimus/platform/'
def sub(t, a, b, n=1):
    assert t.count(a) == n, (a[:80], t.count(a)); return t.replace(a, b)
L, RL = 'QM.lambda1', 'QM.rowLambda1'
ops = 'QueryOps[T](this)'
BODY = {
 'map': "${ QM.map[T, U]('this, 'f, 'resultType, 'pos) }",
 'flatMap': f'{ops}.flatMap[U, F]({RL}[T, F[U]](f))(conv, resultType, pos)',
 'filter': f'{ops}.filter({L}[T, Boolean](p))(pos)',
 'groupBy': f'{ops}.groupBy[U]({L}[T, U](f))(keyType, pos)',
 'aggregateByExplicit': f'{{ QM.assertNotFinal[AggregateType]; QM.assertNotFinal[GroupKeyType]; {ops}.aggregateByExplicit[GroupKeyType, GroupValueType, AggregateType]({L}[Query[GroupValueType], AggregateType](f))(groupKeyType, groupValueType, aggregateType, pos) }}',
 'aggregateByImplicit': "${ AggregateMacros.byImplicit[T, GroupKeyType, GroupValueType, AggregateType]('this, 'groupKeyType, 'groupValueType, 'aggregateType, 'pos) }",
 'extend': f'{ops}.extend[U](field, QM.clientLambda1[DynamicObject, U](f))(fieldType, pos)',
 'shapeTo': f'{ops}.shapeTo[U](QM.clientRowLambda1[DynamicObject, U](f))(shapeToType, pos)',
 'extendTyped': f'{{ QM.assertNotFinal[T]; QM.assertNotFinal[U]; {ops}.extendTyped[U](QM.clientLambda1[T, U](f))(extensionType, pos) }}',
 'extendTypedValue': f'{{ QM.assertNotFinal[T]; QM.assertNotFinal[U]; {ops}.extendTypedValue[U](extVal)(extensionType, pos) }}',
 'extendTypedOrReplaceValue': f'{{ QM.assertNotFinal[T]; QM.assertNotFinal[U]; {ops}.extendTypedOrReplaceValue[U](value)(extensionOrReplaceType, pos) }}',
 'replace': f'{{ QM.assertNotFinal[T]; {ops}.replace[U](QM.clientLambda1[T, U](f))(replaceType, pos) }}',
 'replaceValue': f'{{ QM.assertNotFinal[T]; {ops}.replaceValue[U](repVal)(replaceType, pos) }}',
 'sortBy': f'{ops}.sortBy[U]({L}[T, U](f))(ordering, sortType, pos)',
 'aggregate1': f'{ops}.aggregate[U](aggregator)',
 'aggregate2': f'{ops}.aggregate[U]({L}[T, U](f), aggregator)(aggregateType)',
 'reduce': f'{ops}.reduce[U](QM.clientLambda2[U, U, U](op))',
 'foldLeft': f'{ops}.foldLeft[U](z)(QM.clientLambda2[U, T, U](op))',
 'sum': f'{ops}.sum[U]({L}[T, U](f))(sum)',
 'average1': f'{ops}.average[U](using avg)', 'average2': f'{ops}.average[U]({L}[T, U](f))(avg)',
 'variance1': f'{ops}.variance[U](using v)', 'variance2': f'{ops}.variance[U]({L}[T, U](f))(v)',
 'stddev1': f'{ops}.stddev[U](using stdDev)', 'stddev2': f'{ops}.stddev[U]({L}[T, U](f))(stdDev)',
 'corr': f'{ops}.corr({L}[T, Double](x), {L}[T, Double](y))(cor)',
 'min': f'{ops}.min[U]({L}[T, U](f))(min)', 'max': f'{ops}.max[U]({L}[T, U](f))(max)',
 'count': f'{ops}.count({L}[T, Boolean](f))',
 'on': "${ QM.on[L, R]('this, 'f) }",
 'onNatural': '{ QM.assertNotFinal[L]; QM.assertNotFinal[R]; JoinQueryOps[L, R](this).onNatural }',
 'withLeftDefault': f'JoinQueryOps[L, R](this).withLeftDefault[B]({L}[R, B](f))(b, pos)',
 'withRightDefault': f'JoinQueryOps[L, R](this).withRightDefault[B]({L}[L, B](f))(b, pos)',
 'withLeftDefaultNatural': f'{{ QM.assertNotFinal[B]; QM.assertNotFinal[R]; NaturalJoinQueryOps[L, R](this).withLeftDefaultNatural[B]({L}[R, B](f))(b, pos) }}',
 'withRightDefaultNatural': f'{{ QM.assertNotFinal[B]; QM.assertNotFinal[L]; NaturalJoinQueryOps[L, R](this).withRightDefaultNatural[B]({L}[L, B](f))(b, pos) }}',
 'mapValues': f'GroupQueryOps[T, U](this).mapValues[S]({RL}[U, S](f))(resultType, pos)',
 'customAggregate': "${ AggregateMacros.custom[T]('f) }",
 'reifyLambda': "${ QM.reifyLambda[T]('f) }",
}
used = set()
def one(m):
    head, impl = m.group(1), m.group(2)
    used.add(impl)
    head = re.sub(r'\b(f|p|x|y|op): (?=[^,()]*=>|\([^()]*\) =>|T\))', r'inline \1: ', head)
    head = head.replace('pos: MethodPosition', 'inline pos: MethodPosition')
    return re.sub(r'\bdef ', 'inline def ', head, count=1) + BODY[impl]
def defs(t):
    return re.sub(r'((?:final )?def (?:(?!\bdef ).)*?=\s*)macro QueryMacros\s*\.(\w+)(?:\[[^\n]*\])?', one, t, flags=re.S)

p = root + 'Query.scala'; t = defs(open(p).read())
t = re.sub(r'import optimus.platform.relational.pivot.PivotTableMacros\n', '', t)
PM = 'optimus.platform.relational.pivot.PivotTableMacros3'
t = sub(t, 'final def pivotOn[U](pivotOnLambda: T => U): Any = macro PivotTableMacros.pivotOn[T, U, T]',
  "final transparent inline def pivotOn[U](inline pivotOnLambda: T => U): Any = ${ %s.pivotOn[T, U]('this, 'pivotOnLambda) }" % PM)
t = sub(t, 'final def pivotOnTyped[PivotOnType >: T]: Any = macro PivotTableMacros.pivotOnTyped[T, PivotOnType, T]',
  "final transparent inline def pivotOnTyped[PivotOnType >: T]: Any = ${ %s.pivotOnTyped[T, PivotOnType]('this) }" % PM)
assert 'macro ' not in re.sub(r'//.*|/\*.*?\*/', '', t, flags=re.S), re.findall(r'.*macro .*', t)
open(p, 'w').write(t)
p = root + 'relational/package.scala'; t = defs(open(p).read()); open(p, 'w').write(t)
assert not set(BODY) - used, set(BODY) - used

p = root + 'relational/pivot/PivotTable.scala'; t = open(p).read()
SAME = 'PivotTable[RemainingType, RowType, SrcType]'
def field(n): return f"  transparent inline def {n}[U](inline lambda: RemainingType => U): Any = ${{ PivotTableMacros3.{n}[RemainingType, RowType, SrcType, U]('this, 'lambda) }}\n"
PIVOT = {
 **{n: field(n) for n in ('addRowField', 'addPivotField', 'groupOn')},
 'groupOnTyped': "  transparent inline def groupOnTyped[GroupOnType >: SrcType]: Any = ${ PivotTableMacros3.groupOnTyped[RemainingType, RowType, SrcType, GroupOnType]('this) }\n",
 'addDataField': f'  inline def addDataField(columnName: String, inline lambda: Query[SrcType] => Any): {SAME} = addDataFieldList(Seq(DataField(columnName, optimus.platform.relational.QM.clientLambda1[Query[SrcType], Any](lambda))))\n',
 'map': f"  inline def map[U](inline lambda: Query[SrcType] => U)(implicit inline uType: TypeInfo[U]): {SAME} = ${{ PivotTableMacros3.map[RemainingType, RowType, SrcType, U]('this, 'lambda) }}\n",
}
t, n = re.subn(r'  def (addRowField|addPivotField|addDataField|groupOnTyped|groupOn|map)\b[^\n]*\n(?:    macro [^\n]*\n|(?=    macro))(?:(?:      )[^\n]*\n)*', lambda m: PIVOT[m.group(1)], t); assert n == 6, n
assert 'macro ' not in t
open(p, 'w').write(t)
# Lets users read a row's fields without reflection, and without an import.
p = root + 'relational/pivot/PivotRow.scala'; t = open(p).read()
t = sub(t, 'with PivotRowFactory {\n', 'with PivotRowFactory with Selectable {\n  def selectDynamic(name: String): Any = map.get(name).get\n')
open(p, 'w').write(t)

# compiling source text at run time needs scalac
p = root + 'util/ScalaCompilerUtils.scala'; t = open(p).read()
i, j = t.index('  // we hold this as a lazy val'), t.index('  private val primitiveMapping')
t = t[:i] + t[j:]
t = re.sub(r'(?m)^import (scala\.tools|scala\.reflect|optimus\.tools)[^\n]*\n', '', t); open(p, 'w').write(t)
p = root + 'relational/asm/ASMProxyGenerator.scala'; t = open(p).read()
t = sub(t, 'import scala.reflect.internal\n', ''); t = sub(t, 'import scala.tools.reflect.ToolBoxError\n', ''); t = sub(t, 'new ToolBoxError(', 'new RelationalUnsupportedException(')
t = sub(t, '    val jcm = cm.asInstanceOf[{ def methodToJava(meth: internal.Symbols#MethodSymbol): Method }]\n', '')
t = sub(t, 'jcm.methodToJava(memSym.asInstanceOf[internal.Symbols#MethodSymbol])', '''{
            val ps = memSym.asMethod.paramLists.flatten.map(p => cm.runtimeClass(p.info.erasure))
            cm.runtimeClass(clsSym.asClass).getDeclaredMethods
              .find(m => !m.isSynthetic && m.getName == memSym.name.encodedName.toString && m.getParameterTypes.toList == ps).get
          }''')
open(p, 'w').write(t)
