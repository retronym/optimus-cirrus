# run.sh: the queries of probes/priql, and main/, on the real priql built by each compiler. Compares the trees and the results. Run build.sh and b213.sh first.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; O=${REF_WORK:-$S}/corpus/out213; W=$S/priql3; C=$S/core3; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin
L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2)
mkdir -p $W/{main213,main3}; rm -f $W/tree{213,3}.txt; find $W/main213 $W/main3 -type f -delete
sed 's/^import optimusapi._/import optimus.platform.relational._/; /println("### overload/d;  s/groupBy\[Trade\]/groupBy[Trade, Trade]/; /^  def main/,/^  }/d' $H/../priql/user/Queries.scala > $W/Queries.scala
D=; for m in $(ls $O); do D=$O/$m:$D; done; D2=$W/out213:$D$L2; D3=$W/out:$C/out:$(ls -d $C/deps/* | paste -sd:):$O/stubs:$O/inputs:$O/entityagent:$TQ:$L3:$J8
P=$O/entityplugin:$O/spray_json:$O/utils:$O/collections:$O/alarms:$O/scala_compat:$O/annotations:$O/stagingplugin:$O/core_macro:$(tr : "\n" <<< $L2 | grep -vE "scala-(library|reflect|compiler)" | paste -sd:)
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq
printf 'Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > $W/m.mf; $J/jar cfm $W/agent.jar $W/m.mf -C $O/entityagent .
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
go() { timeout 60 $J/java -XX:+UseSerialGC -javaagent:$W/agent.jar $OPENS $JOPTS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false -cp $2 user.Main > $W/$1.raw 2>&1 || echo "exit $?" >> $W/$1.raw
  grep -vE ' (INFO|DEBUG|WARN) |^Entity Agent|ChainedID' $W/$1.raw | sed -n '/^###/,$p' > $W/$1.txt; }
{ $J/java -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ $Y -Xplugin:$P -P:entity:enableStaging:true -P:entity:loom:true -cp $D2 -d $W/main213 $W/Queries.scala $H/main/*.scala > $W/main213.log 2>&1 && go tree213 $W/main213:$D2 || head -${N:-40} $W/main213.log; } & a=$!
{ $J/java -Xss16m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -language:implicitConversions $Y -Xplugin:$W/plug -P:entityprobe:optimus -P:entityprobe:loom -Ycheck:all -Xcheck-macros -classpath $D3 -d $W/main3 $W/Queries.scala $H/main/*.scala > $W/main3.log 2>&1 && go tree3 $W/main3:$D3 || grep -v ^checking $W/main3.log | head -${N:-40}; } & b=$!
wait $a; wait $b; python3 - $W $H/expected.txt <<'PY'
import re, sys
def load(v):
    t = re.sub(r'(THROWS [^\n]*)\n(?:   [^\n]*\n)+', r'\1\n', open(f'{sys.argv[1]}/tree{v}.txt').read())   # with JOPTS=-Dtrace
    return {n: b.split('\n  => ') for n, _, b in (x.partition('\n') for x in t.split('### ')[1:])}
a, b = load('213'), load('3'); same = trees = 0; bad = []; known = {l.split(':')[0]: l.strip() for l in open(sys.argv[2]) if l.strip() and l[0] != '#'}
for n in a:
    r = a[n][-1] == b.get(n, [None])[-1]; t = a[n][0] == b.get(n, [None])[0]; same += r; trees += t
    if not r or (not t and n not in known): bad.append(n)
threw = [n for n in a if 'THROWS' in a[n][-1]]
print(f'{len(a)} queries: {same} give the same result, of which {len(threw)} the same exception ({", ".join(threw)}); {trees} have the same tree')
for n in known: print('known:', known[n]) if n in a and a[n][0] != b[n][0] else bad.append(n + ' (listed, but the trees match)')
print('UNEXPECTED: ' + ', '.join(bad) if bad else 'nothing unexpected'); sys.exit(bool(bad) or len(a) != 126)
PY
