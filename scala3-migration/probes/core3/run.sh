# run.sh: the unchanged SimpleCalcs.scala on two complete stacks, and compares the results.
#   2.13     core, entity and main built by scalac, the entities with the real plugin in loom mode
#   Scala 3  core, entity and main built by Scala 3, the entities with probes/plugin; the reflection shim replaces scala-reflect
# main/Tour.scala adds what the entity does not use: ported macros, async collections, TypeInfo, pickling, reflection.
# Run build.sh first. Needs core built by 2.13 from this worktree in $REF_WORK/corpus (default $S3_WORK/corpus). Exits 0 if the results match.
set -e
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}; R=$(git -C $H rev-parse --show-toplevel)
J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; O=${REF_WORK:-$S}/corpus/out213; C=$S/core3; W=$(mktemp -d $S/core3run.XXXX); L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp)
P=$R/optimus/platform/projects; SC=$(dirname $H)/simplecalcs; SRC=$P/examples_platform/src/main/scala/optimus/examples/platform/entities/SimpleCalcs.scala
mkdir -p $W/{plug,types,common2,common3,ref,refmain,s3,s3main}; echo "work dir $W"
for m in entityagent stubs alarms annotations scala_compat collections spray_json stagingplugin core_macro inputs utils breadcrumbs core_config debugger gsf_breadcrumbs instrumentation; do D=$D$O/$m:; done
TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2)
D2=$O/core:$D$L2; D3=$C/out:$(ls -d $C/deps/* | paste -sd:):$O/stubs:$O/inputs:$O/entityagent:$TQ:$L3:$J8   # no scala-reflect, and no Scala built by 2.13
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq
scalac() { $J/java -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ $Y "$@"; }
dotc() { local l; l=$(mktemp $W/dotc.XXXX.log); $J/java -Xss8m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -language:implicitConversions "$@" > $l 2>&1 || { grep -v ^checking $l | head -${N:-40}; exit 1; }; }
printf 'Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > $W/m.mf; $J/jar cfm $W/agent.jar $W/m.mf -C $O/entityagent .
REF="-Xplugin:$O/entityplugin:$O/stagingplugin:$O/alarms:$O/scala_compat:$O/annotations:$O/spray_json:$L2 -P:entity:loom:true"
S3="-Xplugin:$W/plug -P:entityprobe:optimus -P:entityprobe:loom -Ycheck:all"
{ $J/javac -nowarn -proc:none -cp $D2 -d $W/common2 $SC/common/*.java; scalac -cp $W/common2:$D2 -d $W/common2 $SC/common/Api.scala; cp -R $SC/common/META-INF $W/common2/
  scalac $REF -cp $W/common2:$D2 -d $W/ref $SRC; scalac $REF -cp $W/ref:$W/common2:$D2 -d $W/refmain $SC/main/Main.scala $H/main/Tour.scala; } & ref=$!
{ dotc -classpath $L3 -d $W/plug $(dirname $H)/plugin/src/{LateInfo,KeyMembers,StoredFields,NestedEntities,EntityProbe,OptimusEntities,DelayedInitBodies,AutoAsync}.scala; cp $(dirname $H)/plugin/res/plugin.properties $W/plug/
  $J/javac -nowarn -proc:none -cp $D3 -d $W/common3 $SC/common/*.java; dotc $Y -classpath $W/common3:$D3 -d $W/common3 $SC/common/Api.scala; cp -R $SC/common/META-INF $W/common3/
  dotc $Y -classpath $D3 -d $W/types $SC/scala3/PropertyInfoTypes.scala   # only for typing: not on the run's class path
  dotc $Y $S3 -classpath $W/types:$W/common3:$D3 -d $W/s3 $SRC; dotc $Y $S3 -classpath $W/types:$W/s3:$W/common3:$D3 -d $W/s3main $SC/main/Main.scala $H/main/Tour.scala; } & s3=$!
wait $ref; wait $s3
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
go() { timeout 60 $J/java -XX:+UseSerialGC -javaagent:$W/agent.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false -cp $3 $2 > $W/$1.raw 2>&1 || echo "exit $?" >> $W/$1.raw
  grep -vE ' (INFO|DEBUG|WARN) |^Entity Agent|ChainedID' $W/$1.raw | sed -E '/^node classes/s/-[0-9]+([ ,)\[]|$)/\1/g' > $W/$1.out; }
set +e; CP2=$W/refmain:$W/ref:$W/common2:$D2; CP3=$W/s3main:$W/s3:$W/common3:$D3
go ref scprobe.Main $CP2 & go s3 scprobe.Main $CP3 & go tour2 optimus.tour.Tour $CP2 & go tour3 optimus.tour.Tour $CP3 & wait
# Only result lines are compared: warnings from other threads interleave, and lambdas are named differently.
r=0; grep -l 'safeTransform error' $W/*.raw && { echo 'the agent failed on a class'; r=1; }; same() { for f in $2 $3; do grep ' = ' $W/$f.out > $W/$f.res; done; echo "== $1: $(wc -l < $W/$2.res) results on 2.13, $(wc -l < $W/$3.res) on Scala 3"; diff $W/$2.res $W/$3.res && [ $(wc -l < $W/$2.res) = $4 ] && echo identical || r=1; }
same "SimpleCalcs, 2.13 (<) and all Scala 3 (>)" ref s3 25; same "Tour, 2.13 (<) and all Scala 3 (>)" tour2 tour3 33; exit $r
