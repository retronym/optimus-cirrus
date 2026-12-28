# run.sh: the same entities compiled by scalac with the real plugin (ref/) and by Scala 3 with
# hand-written plugin output (scala3/), run through the entityagent loom transform.
# Needs probes/corpus built through core and entityplugin in $S3_WORK. Both of those need the staging plugin:
#   copy stagingplugin/src/main/resources/scalac-plugin.xml into $O/stagingplugin, then run build213.sh with
#   X="-Xplugin:$O/stagingplugin:$O/alarms:$O/scala_compat:$O/annotations" (O=$S3_WORK/corpus/out213)
set -e
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}; R=$(git -C $H rev-parse --show-toplevel)
J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; O=$S/corpus/out213; W=$(mktemp -d $S/loom.XXXX); L2=$(cat $S/corpus/libs-2.13.cp)
mkdir -p $W/{common,ref,s3,main,inspect,compat,core3,agent,agent3,patched}; echo "work dir $W"
for m in stubs alarms annotations scala_compat collections spray_json stagingplugin core_macro inputs utils breadcrumbs core_config debugger gsf_breadcrumbs instrumentation core; do D=$D$O/$m:; done; D=$D$L2
S3LIB=$(tr : '\n' < $S/corpus/libs-3.cp | grep -E 'scala3-library|/scala-library' | paste -sd:)
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq
scalac() { $J/java -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ "$@"; }
# patched copies of the sources; the repo itself is not touched
for f in $(sed -n 's/^--- a\///p' $H/*.patch); do mkdir -p $W/patched/$(dirname $f); cp $R/$f $W/patched/$f; done
for p in $H/*.patch; do (cd $W/patched && patch -s -p1 < $p); done
P=$W/patched/optimus/platform/projects; X="-nowarn -proc:none -XDignore.symbol.file --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.base/jdk.internal.vm=ALL-UNNAMED"
cp -R $O/entityagent/. $W/agent/; cp -R $O/entityagent/. $W/agent3/
$J/javac $X -cp $W/agent3:$D -d $W/agent3 $P/entityagent/src/main/java/optimus/graph/loom/*.java
$J/javac $X -cp $W/agent3:$D -d $W/core3 $P/core/src/main/scala/optimus/graph/loom/NodeClassGenerator.java
printf 'Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > $W/m.mf
for a in agent agent3; do $J/jar cfm $W/$a.jar $W/m.mf -C $W/$a .; done
scalac -cp $D -d $W/compat $P/scala_compat/src/main/scala-2.13/optimus/scalacompat/collection/package.scala
$J/javac -nowarn -proc:none -cp $W/agent:$D -d $W/common $H/common/*.java; cp -R $H/common/META-INF $W/common/
$J/javac -nowarn -proc:none -cp $W/agent:$D -d $W/inspect $H/inspect/Inspect.java
scalac $Y -cp $W/common:$W/agent:$D -d $W/common $H/common/Api.scala
scalac $Y -Xplugin:$O/entityplugin:$O/stagingplugin:$O/alarms:$O/scala_compat:$O/annotations:$O/spray_json:$L2 -P:entity:loom:true -cp $W/common:$W/agent:$D -d $W/ref $H/ref/*.scala &
$J/java -Xss8m -cp $(cat $S/corpus/libs-3.cp) dotty.tools.dotc.Main -color:never -nowarn -language:implicitConversions $Y -cp $W/compat:$W/common:$W/agent:$S3LIB:$D -d $W/s3 $H/scala3/*.scala; wait
scalac -cp $W/ref:$W/common:$W/agent:$D -d $W/main $H/main/Main.scala
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
# go <ref|s3> <agent|agent3>; property ids are dropped because they depend on declaration order
go() { local c=; [ $2 = agent3 ] && c=$W/core3:; [ $1 = s3 ] && c=$c$W/compat:$S3LIB:
  timeout 40 $J/java -XX:+UseSerialGC -javaagent:$W/$2.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false -cp $c$W/main:$W/$1:$W/common:$W/$2:$D loomprobe.Main 2>&1 | grep -vE ' (INFO|DEBUG|WARN) |^Entity Agent|ChainedID' | sed -E 's/-[0-9]+( |$)/\1/g' > $W/$1.$2.out; }
set +e; go ref agent & go s3 agent; wait; go ref agent3 & go s3 agent3; wait
echo "== reference (scalac, stock agent)"; cat $W/ref.agent.out
cmp_() { echo "== $1"; diff $W/$2.out $W/$3.out && echo identical; }
cmp_ "scalac: stock agent vs patched agent" ref.agent ref.agent3
cmp_ "stock agent: scalac vs Scala 3" ref.agent s3.agent
cmp_ "patched agent: scalac vs Scala 3" ref.agent3 s3.agent3
for v in ref:agent s3:agent s3:agent3; do echo "== adapter output ${v/:/, }"; $J/java -cp $W/inspect:$W/${v#*:}:$D optimus.graph.loom.Inspect $W/${v%:*}/loomprobe/{Foo,Bar}.class | grep lambda; done
