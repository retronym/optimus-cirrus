# run-nodes.sh: queries whose lambdas call nodes. Compares which lambdas became node functions, whether rows run at the same time, and the results,
# with the entity plugin on 2.13 and with probes/plugin plus the phase from probes/priql/plugin on Scala 3. Run build.sh and b213.sh first. Set PRIQL3_WORK to use a separate build of priql.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; O=${REF_WORK:-$S}/corpus/out213; Q=$S/priql3; PL=${PRIQL3_WORK:-$Q}/plug; W=$S/priql3nodes; C=$S/core3; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; mkdir -p $W/{a,b,c,plug}; find $W/{a,b,c} -type f -delete
L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2)
D=; for m in $(ls $O); do D=$O/$m:$D; done; D2=$Q/out213:$D$L2; D3=${PRIQL3_WORK:-$Q}/out:$C/out:$(ls -d $C/deps/* | paste -sd:):$O/stubs:$O/inputs:$O/entityagent:$TQ:$L3:$J8
P=$O/entityplugin:$O/spray_json:$O/utils:$O/collections:$O/alarms:$O/scala_compat:$O/annotations:$O/stagingplugin:$O/core_macro:$(tr : "\n" <<< $L2 | grep -vE "scala-(library|reflect|compiler)" | paste -sd:)
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
go() { timeout 60 $J/java -XX:+UseSerialGC -javaagent:$Q/agent.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false -Doptimus.gthread.ideal=4 -cp $W/$1:$2 user.NodeMain > $W/$1.raw 2>&1; grep -vE ' (INFO|DEBUG|WARN) |^Entity Agent|ChainedID' $W/$1.raw | sed -n '/^###/,$p' > $W/$1.txt; }
D3C() { $J/java -Xss16m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -language:implicitConversions $Y "$@"; }
[ $W/plug/plugin.properties -nt $H/../priql/plugin/AsyncVariants.scala ] || { $J/java -cp $L3 dotty.tools.dotc.Main -nowarn -classpath $L3 -d $W/plug $H/../priql/plugin/AsyncVariants.scala; cp $H/../priql/plugin/res/plugin.properties $W/plug/; }
E3="-Xplugin:$PL -P:entityprobe:optimus -P:entityprobe:loom -Ycheck:all -classpath $D3"
{ $J/java -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ $Y -Xplugin:$P -P:entity:enableStaging:true -P:entity:loom:true -cp $D2 -d $W/a $H/nodes/*.scala > $W/a.log 2>&1 && go a $D2 || head -30 $W/a.log; } &
{ D3C $E3 -d $W/b $H/nodes/*.scala > $W/b.log 2>&1 && go b $D3 || grep -v ^checking $W/b.log | head -30; } &
{ D3C $E3 -Xplugin:$W/plug -d $W/c $H/nodes/*.scala > $W/c.log 2>&1 && go c $D3 || grep -v ^checking $W/c.log | head -30; } & wait
grep -l 'safeTransform error' $W/[abc].raw && echo 'the agent failed on a class, see above' && exit 1
python3 - $W <<'PY'
import sys
def load(v): return {x.split('\n')[0]: tuple(l.strip() for l in x.split('\n')[1:3]) for x in open(f'{sys.argv[1]}/{v}.txt').read().split('### ')[1:]}
a, b, c = map(load, 'abc'); bad = 0
for n in a:
    ok = a[n] == c.get(n); bad += not ok
    print(('same   ' if ok else 'DIFFERS'), n, '|', *a[n], '' if ok else f'| Scala 3: {c.get(n)}', '' if b.get(n) == a[n] else f'| without the phase: {b.get(n)}')
print(f'{len(a) - bad} of {len(a)} the same'); sys.exit(bool(bad) or not a)
PY
