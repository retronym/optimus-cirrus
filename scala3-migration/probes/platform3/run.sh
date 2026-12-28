# run.sh: real code from the dal, platform and profiler modules (files.txt), compiled by 2.13 and by Scala 3 through every phase. Then looks for references that would
# fail when run, and runs main/, which drives ScenarioMap from UI handlers, on both. The list is every file outside core and priql that 2.13 can compile against the
# public export, except those that define macros, or need a missing Java library or a file outside the list. stand-in.scala replaces the platform module package object.
# Needs probes/corpus in $REF_WORK or $S3_WORK, and probes/core3 and probes/priql3 (build.sh and b213.sh) in $S3_WORK. Exits 0 if the results match. About 35 seconds.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; R=$(git -C $H rev-parse --show-toplevel); O=${REF_WORK:-$S}/corpus/out213; Q=$S/priql3; C=$S/core3; W=$S/platform3; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin
mkdir -p $W/{a,c,src}; find $W/{a,c,src} -type f -delete; L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp)
TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2)
D=; for m in $(ls $O); do D=$O/$m:$D; done; D2=$Q/out213:$D$L2; D3=$Q/out:$C/out:$(ls -d $C/deps/* | paste -sd:):$O/stubs:$O/inputs:$O/entityagent:$TQ:$L3:$J8
P=$O/entityplugin:$O/spray_json:$O/utils:$O/collections:$O/alarms:$O/scala_compat:$O/annotations:$O/stagingplugin:$O/core_macro:$(tr : "\n" <<< $L2 | grep -vE "scala-(library|reflect|compiler)" | paste -sd:)
Y="-nowarn -Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq"; JV="-nowarn -proc:none"
(cd $R && tar cf - -T $H/files.txt) | tar xf - -C $W/src; cp $H/stand-in.scala $H/main/Main.scala $W/src/; find $W/src -type f > $W/files; grep '\.java$' $W/files > $W/java
two() { $J/java -Xss16m -Xmx4g -cp $L2 scala.tools.nsc.Main $Y -language:_ -Xplugin:$P -P:entity:enableStaging:true -P:entity:loom:true -cp $Q/out213:$D$L2 -d $W/a @$W/files > $W/a.log 2>&1; r=$?; echo "2.13: exit $r, $(grep -c ': error:' $W/a.log) errors"; }
three() { $J/java -Xss16m -Xmx6g -cp $L3 dotty.tools.dotc.Main -color:never $Y -Xplugin:$Q/plug -Xplugin:$W/plug -P:entityprobe:optimus -P:entityprobe:loom -source:3.0-migration -Ycheck:all -language:implicitConversions,higherKinds,existentials,postfixOps,reflectiveCalls -classpath $D3 -d $W/c @$W/files3 > $W/c.log 2>&1; r=$?; echo "Scala 3: exit $r, $(grep -cE '^-- .*Error: ' $W/c.log) errors"; }
mkdir -p $W/src3; find $W/src3 -type f -delete; cp -R $W/src/. $W/src3/; grep -rl 'scala\.reflect\.runtime' $W/src3 | xargs sed -i 's/scala\.reflect\.runtime/optimus.reflect/g'; sed "s|^$W/src/|$W/src3/|" $W/files > $W/files3
# dal_core is normally built without the entity plugin, which rejects this class and one more, StreamsConfig, that files.txt leaves out.
sed -i 's/^final case class PathHashRepr/@embeddable &/; s/@embeddable final case class PathHashRepr/@optimus.platform.embeddable final case class PathHashRepr/' $W/src/optimus/platform/projects/dal_core/src/main/scala/optimus/platform/dsi/versioning/SlotMetadata.scala
mkdir -p $W/plug; $J/java -cp $L3 dotty.tools.dotc.Main -nowarn -classpath $L3 -d $W/plug $H/../priql/plugin/AsyncVariants.scala; cp $H/../priql/plugin/res/plugin.properties $W/plug/
two & three & wait
$J/javac $JV -cp $W/c:$D3 -d $W/c @$W/java 2>&1 | grep -v '^Note' | tail -3; echo "javac: exit ${PIPESTATUS[0]}"; echo "$(wc -l < $W/files) files, $(find $W/c -name '*.class' | wc -l) classes on Scala 3"
$J/javac $JV -cp $W/a:$D2 -d $W/a @$W/java 2>&1 | grep -v '^Note'
$J/java -cp $(tr : '\n' <<< $L2 | grep -E '/asm-9' | head -1) $H/../core3/LinkCheck.java $W/c:$D3 $W/c
# main/ runs on both. 2.13 needs its own lambdas-to-nodes step, and Scala 3 the phase from probes/priql/plugin.
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
go() { timeout 60 $J/java -XX:+UseSerialGC -javaagent:$Q/agent.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false -Doptimus.gthread.ideal=4 -cp $W/$1:$2 optimus.platform3test.Main > $W/$1.raw 2>&1; grep '^###' $W/$1.raw > $W/$1.txt; }
go a $D2 & go c $D3 & wait
grep -l 'safeTransform error' $W/*.raw && echo 'the agent failed on a class' && exit 1
diff $W/a.txt $W/c.txt && [ $(wc -l < $W/a.txt) = 12 ] && echo 'ScenarioMap: identical, 12 results'
