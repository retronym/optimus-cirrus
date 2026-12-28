# run.sh: the unchanged SimpleCalcs.scala compiled by scalac with the real plugin in loom mode, and by Scala 3 with the
# probe plugin, each with the same Main, on the agent built from this worktree. Takes about a minute at most. Exits 0 if the results match.
# Needs probes/corpus built from this commit through core and entityplugin, in $REF_WORK or $S3_WORK. An older build fails with NoSuchMethodError.
set -e
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}; R=$(git -C $H rev-parse --show-toplevel)
J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; O=${REF_WORK:-$S}/corpus/out213; W=$(mktemp -d $S/simplecalcs.XXXX); L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp)
P=$R/optimus/platform/projects; SRC=$P/examples_platform/src/main/scala/optimus/examples/platform/entities/SimpleCalcs.scala
mkdir -p $W/{common,ref,s3,inline,refmain,s3main,types,compat,core,agent,plug}; echo "work dir $W"
for m in stubs alarms annotations scala_compat collections spray_json stagingplugin core_macro inputs utils breadcrumbs core_config debugger gsf_breadcrumbs instrumentation core; do D=$D$O/$m:; done; D=$D$L2
S3LIB=$(tr : '\n' < $S/corpus/libs-3.cp | grep -E 'scala3-library|/scala-library' | paste -sd:)
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq
scalac() { $J/java -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ "$@"; }
dotc() { $J/java -Xss8m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -language:implicitConversions "$@"; }
X="-nowarn -proc:none -XDignore.symbol.file --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.base/jdk.internal.vm=ALL-UNNAMED"
# The agent, NodeClassGenerator and scala_compat come from the worktree; everything else from the stock corpus build.
{ cp -R $O/entityagent/. $W/agent/
  $J/javac $X -cp $W/agent:$D -d $W/agent $P/entityagent/src/main/java/optimus/graph/loom/*.java
  $J/javac $X -cp $W/agent:$D -d $W/core $P/core/src/main/scala/optimus/graph/loom/NodeClassGenerator.java
  printf 'Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > $W/m.mf
  $J/jar cfm $W/agent.jar $W/m.mf -C $W/agent .; } & agent=$!
scalac -cp $D -d $W/compat $P/scala_compat/src/main/scala-2.13/optimus/scalacompat/collection/package.scala & compat=$!
dotc -classpath $L3 -d $W/plug $H/../plugin/src/{LateInfo,KeyMembers,StoredFields,NestedEntities,EntityProbe,OptimusEntities,DelayedInitBodies,AutoAsync}.scala & plug=$!
wait $agent; wait $compat; wait $plug; cp $H/../plugin/res/plugin.properties $W/plug/
$J/javac -nowarn -proc:none -cp $W/agent:$D -d $W/common $H/common/*.java; cp -R $H/common/META-INF $W/common/
scalac $Y -cp $W/common:$W/agent:$D -d $W/common $H/common/Api.scala
REF="-Xplugin:$O/entityplugin:$O/stagingplugin:$O/alarms:$O/scala_compat:$O/annotations:$O/spray_json:$L2 -P:entity:loom:true"
S3="-Xplugin:$W/plug -P:entityprobe:optimus -P:entityprobe:loom"; C3=$W/compat:$W/common:$W/agent:$S3LIB:$D
{ scalac $Y $REF -cp $W/common:$W/agent:$D -d $W/ref $SRC
  scalac $Y $REF -cp $W/ref:$W/common:$W/agent:$D -d $W/refmain $H/main/Main.scala; } & ref=$!
{ dotc $Y -classpath $C3 -d $W/types $H/scala3/PropertyInfoTypes.scala
  dotc $Y $S3 -Ycheck:all -classpath $W/types:$C3 -d $W/s3 $SRC > $W/s3.log 2>&1 || { grep -v ^checking $W/s3.log | head -30; exit 1; }
  dotc $Y $S3 -Ycheck:all -classpath $W/s3:$W/types:$C3 -d $W/s3main $H/main/Main.scala > $W/s3main.log 2>&1 || { grep -v ^checking $W/s3main.log | head -30; exit 1; }; } & s3=$!
wait $ref; wait $s3
dotc $Y $S3 -classpath $W/s3:$W/types:$C3 -d $W/inline $H/scala3/InlineLib.scala
dotc $Y $S3 -classpath $W/inline:$W/s3:$W/types:$C3 -d $W/inline $H/scala3/InlineMain.scala
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
# go <output> <main dir:entity dir> <extra classpath>. PropertyInfoTypes is not on it: no call to it may survive.
go() { main=scprobe.${4:-Main}; timeout 40 $J/java -XX:+UseSerialGC -javaagent:$W/agent.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false -cp $W/core:$3$2:$W/common:$W/agent:$D $main > $W/$1.raw 2>&1
  grep -vE ' (INFO|DEBUG|WARN) |^Entity Agent|ChainedID' $W/$1.raw | sed -E '/^node classes/s/-[0-9]+([ ,)\[]|$)/\1/g' > $W/$1.out; }
set +e
go ref $W/refmain:$W/ref "" & go s3 $W/s3main:$W/s3 $W/compat:$S3LIB: & go mixed $W/refmain:$W/s3 $W/compat:$S3LIB: & go inline $W/inline $W/compat:$S3LIB: InlineMain & wait
echo "== 2.13"; cat $W/ref.out
echo "== Scala 3 entity and Scala 3 main, against 2.13 ($(grep -c ' = ' $W/s3.out) results)"; diff $W/ref.out $W/s3.out && echo identical
echo "== Scala 3 entity and 2.13 main, against 2.13"; diff $W/ref.out $W/mixed.out && echo identical
api() { for c in optimus.examples.platform.entities.SimpleCalcs 'optimus.examples.platform.entities.SimpleCalcs$'; do $J/javap -p -v -cp $W/$1 $c | python3 $H/shape.py; done; }
echo "== private nodes called through inline methods, Scala 3 only"; cat $W/inline.out
echo "== class files: 2.13 (<) and Scala 3 (>)"; diff <(api ref) <(api s3)
meta() { $J/javap -p -v -cp $W/$1 'scprobe.Main$' | python3 $H/loom.py; }
echo "== @loom of Main, lambdas by source column: 2.13 (<) and Scala 3 (>)"; diff <(meta refmain) <(meta s3main) && echo identical
# The other diffs are expected; the entity's results are what must match.
[ $(grep -c ' = ' $W/ref.out) = 25 ] && cmp -s $W/ref.out $W/s3.out && [ $(grep -c " = ok" $W/inline.out) = 6 ]
