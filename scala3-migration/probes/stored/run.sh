# run.sh: stored entities, embeddables and their metadata files. Runs the repo's own naming tests, unchanged, on classes built by each compiler, so the
# names that Scala 3 produces are compared with the golden files recorded on 2.13. expected.txt holds the known differences: types that Scala 3 infers differently. Then compares the output of main/, which reads stored values.
# Needs probes/corpus in $REF_WORK or $S3_WORK, and probes/core3 and probes/priql3 (build.sh and b213.sh) in $S3_WORK. Exits 0 if everything matches. About 40 seconds.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; R=$(git -C $H rev-parse --show-toplevel)/optimus/platform/projects; O=${REF_WORK:-$S}/corpus/out213; Q=$S/priql3; C=$S/core3; W=$S/stored3; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin
mkdir -p $W/{a,c,plug}; find $W/{a,c,plug} -type f -delete; L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); JU=$(coursier fetch -p junit:junit:4.13.2)
TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2)
D=; for m in $(ls $O); do D=$O/$m:$D; done; D2=$Q/out213:$D$L2:$JU; D3=$Q/out:$C/out:$(ls -d $C/deps/* | paste -sd:):$O/stubs:$O/inputs:$O/entityagent:$TQ:$L3:$J8:$JU
P=$O/entityplugin:$O/spray_json:$O/utils:$O/collections:$O/alarms:$O/scala_compat:$O/annotations:$O/stagingplugin:$O/core_macro:$(tr : "\n" <<< $L2 | grep -vE "scala-(library|reflect|compiler)" | paste -sd:)
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq; T=$(ls $R/{core,priql}/src/test/scala/optimus/platform/names/*.scala $R/core/src/test/scala/optimus/config/scoped/json/NodeConfigurationJson.scala); RES=$R/core/src/test/resources:$R/priql/src/test/resources
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
$J/java -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -classpath $L3 -d $W/plug $H/../plugin/src/{LateInfo,KeyMembers,StoredFields,NestedEntities,EntityProbe,OptimusEntities,DelayedInitBodies,AutoAsync}.scala || exit 1; cp $H/../plugin/res/plugin.properties $W/plug/ 2>/dev/null || cp $Q/plug/plugin.properties $W/plug/
go() { local cp=$W/$1:$RES:$2 v=$1 r="$J/java -XX:+UseSerialGC -javaagent:$Q/agent.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false"
  mkdir -p $W/names-$v; timeout 60 $r -Doptimus.names.update=$W/names-$v -cp $cp org.junit.runner.JUnitCore optimus.platform.names.{CoreNamesTest,QueryNamesTest} > $W/$v.junit 2>&1; timeout 60 $r -cp $cp optimus.storedtest.Main > $W/$v.raw 2>&1; grep '^###' $W/$v.raw > $W/$v.txt; }
{ $J/java -Xss16m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ $Y -Xplugin:$P -P:entity:enableStaging:true -P:entity:loom:true -cp $D2 -d $W/a $T $H/main/*.scala > $W/a.log 2>&1 && go a $D2 || tail -20 $W/a.log; } &
{ $J/java -Xss16m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn $Y -Xplugin:$W/plug -P:entityprobe:optimus -P:entityprobe:loom -source:3.0-migration -Ycheck:all -language:implicitConversions,reflectiveCalls -classpath $D3 -d $W/c $H/../simplecalcs/scala3/PropertyInfoTypes.scala $T $H/main/*.scala > $W/c.log 2>&1 && go c $D3 || grep -v ^checking $W/c.log | head -60; } & wait
grep -l 'safeTransform error' $W/*.{raw,junit} && echo 'the agent failed on a class' && exit 1
# The tests write the names they find. 2.13 has to give the golden files, and Scala 3 the same apart from expected.txt.
r=0
for f in $(cd $W/names-a && ls); do G=$(ls $R/{core,priql}/src/test/resources/optimus/platform/names/$f 2>/dev/null); cmp $G $W/names-a/$f || r=1; diff $G $W/names-c/$f | grep '^[<>]' | sed "s|^|$f |"; done > $W/differences.txt
n=$(cat $R/{core,priql}/src/test/resources/optimus/platform/names/*.txt | wc -l)
[ $(ls $W/names-c | wc -l) = 7 ] && diff $H/expected.txt $W/differences.txt && echo "names: $n, of which $(grep -c '<' $W/differences.txt) differ as expected" || r=1
diff $W/a.txt $W/c.txt && [ -s $W/a.txt ] && echo "main: identical, $(wc -l < $W/a.txt) results" && exit $r; exit 1
