# setup.sh: sourced by run.sh and run-gaps.sh. Builds the agent twice and defines the helpers.
#   agent   the agent before any Scala 3 change, from $BASE
#   agent3  the agent in the working tree
# Needs probes/corpus built through core and entityplugin in $S3_WORK. Both of those need the staging plugin:
#   copy stagingplugin/src/main/resources/scalac-plugin.xml into $O/stagingplugin, then run build213.sh with
#   X="-Xplugin:$O/stagingplugin:$O/alarms:$O/scala_compat:$O/annotations" (O=$S3_WORK/corpus/out213)
set -e
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}; R=$(git -C $H rev-parse --show-toplevel); BASE=ed0aab2e
J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; O=$S/corpus/out213; W=$(mktemp -d $S/loom.XXXX); L2=$(cat $S/corpus/libs-2.13.cp)
mkdir -p $W/{common,ref,s3,main,inspect,compat,core1,core3,agent,agent3,stock,patched}; echo "work dir $W"
for m in stubs alarms annotations scala_compat collections spray_json stagingplugin core_macro inputs utils breadcrumbs core_config debugger gsf_breadcrumbs instrumentation core; do D=$D$O/$m:; done; D=$D$L2
S3LIB=$(tr : '\n' < $S/corpus/libs-3.cp | grep -E 'scala3-library|/scala-library' | paste -sd:)
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq
scalac() { $J/java -Xss8m -XX:+UseSerialGC -cp $L2 scala.tools.nsc.Main -nowarn -language:_ "$@"; }
scalacPlugin() { scalac $Y -Xplugin:$O/entityplugin:$O/stagingplugin:$O/alarms:$O/scala_compat:$O/annotations:$O/spray_json:$L2 -P:entity:loom:true -cp $W/common:$W/agent:$D "$@"; }
scala3c() { $J/java -Xss8m -XX:+UseSerialGC -cp $(cat $S/corpus/libs-3.cp) dotty.tools.dotc.Main -color:never -nowarn -language:implicitConversions $Y -cp $W/compat:$W/common:$W/agent:$S3LIB:$D "$@"; }

A=optimus/platform/projects/entityagent/src/main/java/optimus/graph/loom; C=optimus/platform/projects/core/src/main/scala/optimus/graph/loom; P=optimus/platform/projects/core/src/main/scala/optimus/platform/PluginHelpers.java
git -C $R archive $BASE $A $C $P | tar -x -C $W/stock
mkdir -p $W/patched/$A $W/patched/$C $W/patched/$(dirname $P); cp -R $R/$A/. $W/patched/$A/; cp -R $R/$C/. $W/patched/$C/; cp $R/$P $W/patched/$P
X="-nowarn -XDsuppressNotes -proc:none -XDignore.symbol.file --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.base/jdk.internal.vm=ALL-UNNAMED"
printf 'Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > $W/m.mf
# buildAgent <agent dir> <core dir> <sources>
buildAgent() { cp -R $O/entityagent/. $W/$1/; $J/javac $X -cp $W/$1:$D -d $W/$1 $W/$3/$A/*.java; $J/javac $X -cp $W/$1:$D -d $W/$2 $W/$3/$C/*.java $W/$3/$P; $J/jar cfm $W/$1.jar $W/m.mf -C $W/$1 .; }
buildAgent agent core1 stock & buildAgent agent3 core3 patched & wait %1 %2
scalac -cp $D -d $W/compat $R/optimus/platform/projects/scala_compat/src/main/scala-2.13/optimus/scalacompat/collection/package.scala &
$J/javac -nowarn -XDsuppressNotes -proc:none -cp $W/agent:$D -d $W/common $H/common/*.java; cp -R $H/common/META-INF $W/common/
$J/javac -nowarn -XDsuppressNotes -proc:none -cp $W/agent:$D -d $W/inspect $H/inspect/Inspect.java
scalac $Y -cp $W/common:$W/agent:$D -d $W/common $H/common/Api.scala; wait
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
# go <ref|s3> <agent|agent3> <main class> <output suffix> <jvm flags>; property ids are dropped because they depend on declaration order
go() { local b=$1 a=$2 m=$3 o=$W/$1.$2$4.out c=$W/core1:; shift 4; [ $a = agent3 ] && c=$W/core3:; [ $b = s3 ] && c=$c$W/compat:$S3LIB:
  timeout 40 $J/java -XX:+UseSerialGC -javaagent:$W/$a.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false "$@" -cp $c$W/main:$W/$b:$W/common:$W/$a:$D $m > $o.raw 2>&1 || echo "exit $?" >> $o.raw
  grep -vE ' (INFO|DEBUG|WARN) |^Entity Agent|ChainedID' $o.raw | sed -E 's/-[0-9]+( |$)/\1/g; s|/0x[0-9a-f]+||g; s/ \(loomprobe.* is in unnamed module.*//' > $o; }
# the caller of a body ("< ...") depends on which thread ran it, so it is not compared
cmp_() { echo "== $1"; diff <(sed 's/ < .*//' $W/$2.out) <(sed 's/ < .*//' $W/$3.out) && echo identical; }
