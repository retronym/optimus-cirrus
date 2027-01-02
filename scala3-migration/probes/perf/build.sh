# build.sh: compiles main/Cases.scala three ways into $S3_WORK/perf, with the same options as the platform: no optimizer on either compiler.
#   states   2.13, async code as state machines
#   loom     2.13, loom mode
#   scala3   Scala 3, loom mode
# Core has no code that the entity plugin compiles, so both 2.13 variants use the same build of it. Needs core built by both compilers, as probes/autoasync does.
set -e; H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; O=${REF_WORK:-$S}/corpus/out213; W=$S/perf; C=$S/core3; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; mkdir -p $W/{plug,types,states,loom,scala3}
find $W/plug $W/types $W/states $W/loom $W/scala3 -type f -delete
L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); M=~/.m2/repository; Q=~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2
TQ=$(ls $Q/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2)
JMH=$M/org/openjdk/jmh/jmh-core/1.37/jmh-core-1.37.jar:$M/net/sf/jopt-simple/jopt-simple/5.0.4/jopt-simple-5.0.4.jar:$M/org/apache/commons/commons-math3/3.6.1/commons-math3-3.6.1.jar; GEN=$M/org/openjdk/jmh/jmh-generator-annprocess/1.37/jmh-generator-annprocess-1.37.jar
D=; for m in $(ls $O); do D=$O/$m:$D; done; D2=$D$L2; D3=$C/out:$(ls -d $C/deps/* | paste -sd:):$O/stubs:$O/inputs:$O/entityagent:$TQ:$L3:$J8
P=$O/entityplugin:$O/spray_json:$O/utils:$O/collections:$O/alarms:$O/scala_compat:$O/annotations:$O/stagingplugin:$O/core_macro:$(tr : "\n" <<< $L2 | grep -vE "scala-(library|reflect|compiler)" | paste -sd:)
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq
two() { v=$1; shift; $J/java -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ $Y -Xplugin:$P -P:entity:enableStaging:true "$@" -cp $D2 -d $W/$v $H/main/*.scala; }
three() { $J/java -Xss16m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -language:implicitConversions $Y "$@"; }
printf 'Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > $W/m.mf; $J/jar cfm $W/agent.jar $W/m.mf -C $O/entityagent .
two states & a=$!; two loom -P:entity:loom:true & b=$!
{ three -classpath $D3 -d $W/types $H/../simplecalcs/scala3/PropertyInfoTypes.scala & t=$!; bash $H/../plugin/build.sh $L3 $W/plug; wait $t; three -Xplugin:$W/plug -P:entityprobe:optimus -P:entityprobe:loom -classpath $W/types:$D3 -d $W/scala3 $H/main/*.scala; } & c=$!
wait $a; wait $b; wait $c
for v in states loom scala3; do [ $v = scala3 ] && cp=$D3 || cp=$D2; $J/javac -nowarn -processorpath $GEN:$JMH -cp $W/$v:$JMH:$cp -d $W/$v $H/jmh/*.java; echo "$W/$v:$JMH:$cp" > $W/$v.cp
  echo "$v: $(ls $W/$v/bench/{Nodes,Grid,Runs}*.class | wc -l) class files, $(cat $W/$v/bench/{Nodes,Grid,Runs}*.class | wc -c) bytes"; done
