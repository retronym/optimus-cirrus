# b213.sh: compile priql with 2.13 and the entity plugin, as the reference. Needs core and its modules, and entityplugin, built by probes/corpus in $REF_WORK or $S3_WORK.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; R=$(git -C $H rev-parse --show-toplevel); O=${REF_WORK:-$S}/corpus/out213; W=$S/priql3
export JAVA_HOME=~/.sdkman/candidates/java/21.0.12+1.1-tem; J=$JAVA_HOME/bin; L2=$(cat $S/corpus/libs-2.13.cp); M=$R/optimus/platform/projects/priql/src/main
mkdir -p $W/{proto213,out213}; find $W/proto213 $W/out213 -type f -delete
bash $H/proto.sh $W/proto213
(find $M/scala* $M/java \( -name '*.scala' -o -name '*.java' \) 2>/dev/null | grep -v scala-2.12; find $W/proto213 -name '*.java'; ls $H/../corpus/stubs-priql/RuntimeCompiler.scala) > $W/srcs213
D=; for m in $(ls $O); do D=$O/$m:$D; done
P=$O/entityplugin:$O/spray_json:$O/utils:$O/collections:$O/alarms:$O/scala_compat:$O/annotations:$O/stagingplugin:$O/core_macro:$(tr : "\n" <<< $L2 | grep -vE "scala-(library|reflect|compiler)" | paste -sd:)
$J/java -Xss8m -Xmx4g -cp $L2 scala.tools.nsc.Main -nowarn -Xmaxerrs 2000 -language:_ -Ymacro-annotations -Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq -Xplugin:$P -P:entity:enableStaging:true -P:entity:loom:true -cp $D$L2 -d $W/out213 @$W/srcs213 > $W/log213 2>&1; r=$?
echo "priql 2.13: exit $r, $(grep -c 'error:' $W/log213) errors"; [ $r = 0 ] || exit 1
grep '\.java$' $W/srcs213 > $W/jsrcs213; $J/javac -nowarn -proc:none -cp $W/out213:$D$L2 -d $W/out213 @$W/jsrcs213 2>&1 | grep -v '^Note' ; echo "javac exit ${PIPESTATUS[0]}"
