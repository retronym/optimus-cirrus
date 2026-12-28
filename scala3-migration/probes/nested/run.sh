# run.sh: entities inside classes, and tweak handlers, with the entity plugin on 2.13 and the probe plugin on Scala 3. Compares the output of user/,
# which also runs main/, and the files that list the entities. Prints the errors for the code in errors/. Exits 0 if all results match. About 20 seconds.
# Needs core built by both compilers: probes/corpus in $REF_WORK or $S3_WORK, and probes/core3 in $S3_WORK.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; O=${REF_WORK:-$S}/corpus/out213; W=$(mktemp -d $S/nested.XXXX); C=$S/core3; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; mkdir -p $W/{a,c,plug,types,agent}; echo "work dir $W"
L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2)
D=; for m in $(ls $O); do D=$O/$m:$D; done; D2=$D$L2; D3=$C/out:$(ls -d $C/deps/* | paste -sd:):$O/stubs:$O/inputs:$O/entityagent:$TQ:$L3:$J8
P=$O/entityplugin:$O/spray_json:$O/utils:$O/collections:$O/alarms:$O/scala_compat:$O/annotations:$O/stagingplugin:$O/core_macro:$(tr : "\n" <<< $L2 | grep -vE "scala-(library|reflect|compiler)" | paste -sd:)
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
dotc() { $J/java -Xss16m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -language:implicitConversions "$@"; }
go() { timeout 60 $J/java -XX:+UseSerialGC -javaagent:$W/agent.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false -Doptimus.gthread.ideal=4 -cp $2 enest.User > $W/$1.raw 2>&1; grep '^###' $W/$1.raw > $W/$1.txt; }
printf 'Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > $W/m.mf; $J/jar cfm $W/agent.jar $W/m.mf -C $O/entityagent . &
dotc $Y -classpath $D3 -d $W/types $H/../simplecalcs/scala3/PropertyInfoTypes.scala & types=$!
dotc -classpath $L3 -d $W/plug $H/../plugin/src/{LateInfo,KeyMembers,StoredFields,NestedEntities,EntityProbe,OptimusEntities,DelayedInitBodies,AutoAsync}.scala && cp $H/../plugin/res/plugin.properties $W/plug/ & wait
scalac() { $J/java -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ $Y -Xplugin:$P -P:entity:enableStaging:true -P:entity:loom:true "$@"; }
probec() { dotc $Y -Xplugin:$W/plug -P:entityprobe:optimus -P:entityprobe:loom "$@"; }
mkdir -p $W/{au,cu,ea,ec}
{ scalac -cp $D2 -d $W/a $H/main/*.scala > $W/a.log 2>&1 && scalac -cp $W/a:$D2 -d $W/au $H/user/*.scala > $W/a.log 2>&1 && go a $W/au:$W/a:$D2 || grep -v Async $W/a.log | head -30; } &
{ probec -Ycheck:all -classpath $W/types:$D3 -d $W/c $H/main/*.scala > $W/c.log 2>&1 && probec -Ycheck:all -classpath $W/c:$W/types:$D3 -d $W/cu $H/user/*.scala > $W/c.log 2>&1 && go c $W/cu:$W/c:$D3 || grep -v ^checking $W/c.log | head -40; } &
F="Stored Local Handlers Unused ListResult LoomOff"
for f in $F; do
  scalac -cp $D2 -d $W/ea $H/errors/$f.scala > $W/$f.a 2>&1 &
  probec -classpath $W/types:$D3 -d $W/ec $H/errors/$f.scala > $W/$f.c 2>&1 &
done; wait
echo "== errors, 2.13"; for f in $F; do grep 'error: ' $W/$f.a; done | sed 's/.*errors.//'
echo "== errors, Scala 3"; for f in $F; do grep -E '^-- .*Error|^ *\| *[A-Z@a-z]' $W/$f.c; done | sed 's/.*errors.//'
echo "== entity files"; python3 - $W <<'PY'
import json, pathlib, sys
a, c = (pathlib.Path(sys.argv[1]) / d for d in 'ac')
load = lambda p: sorted(json.loads(p.read_text()), key=lambda e: e['fullClassName'])
for f in sorted(a.rglob('*.json')):
    x, y = load(f), load(c / f.relative_to(a)); print(f.name, 'identical' if x == y else 'DIFFERS', len(x))
    for e in x: e in y or print('  < ', e)
    for e in y: e in x or print('  > ', e)
PY
grep -l 'safeTransform error' $W/*.raw && echo 'the agent failed on a class' && exit 1
diff $W/a.txt $W/c.txt && [ $(wc -l < $W/a.txt) = 55 ] && echo 'identical, 55 results'
