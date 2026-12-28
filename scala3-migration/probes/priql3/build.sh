# build.sh [extra dotc flags]: compile priql with Scala 3 against the core that core3/build.sh made. The sources are the repo's own, except for
#   replaced.txt  files with a Scala 3 version in scala-3/, or that only drive scalac
#   split.py      macro definitions moved out of the traits that declare them
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; R=$(git -C $H rev-parse --show-toplevel); O=${REF_WORK:-$S}/corpus/out213; W=${PRIQL3_WORK:-$S/priql3}; C=$S/core3
J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; L3=$(cat $S/corpus/libs-3.cp); M=$R/optimus/platform/projects/priql/src/main
TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar)
CP=$C/out:$(ls -d $C/deps/* | paste -sd:):$O/stubs:$O/inputs:$O/entityagent:$TQ:$L3
mkdir -p $W/{src,out}; find $W/src $W/out -type f -delete
[ -d $W/proto ] || { mkdir $W/proto; bash $H/proto.sh $W/proto; }
(cd $M && find scala scala-2.13 java \( -name '*.scala' -o -name '*.java' \) 2>/dev/null) | grep -vxFf <(sed 's/ *#.*//;/^$/d' $H/replaced.txt; echo -) > $W/list
(cd $M && tar cf - -T $W/list) | tar xf - -C $W/src; cp -R $W/proto $W/src/
[ -f $H/split.py ] && { python3 $H/split.py $W/src || exit 1; }
cp -R $H/scala-3 $W/src/; cp $H/../simplecalcs/scala3/PropertyInfoTypes.scala $W/src/   # the plugin needs the second one to type property infos
grep -rlE 'scala\.reflect\.runtime' $W/src | xargs sed -i 's/scala\.reflect\.runtime/optimus.reflect/g'
find $W/src -name '*.scala' -o -name '*.java' > $W/srcs
G=$H/../plugin; mkdir -p $W/plug   # node methods and loom metadata come from the Scala 3 entity plugin prototype
[ -z "$(find $G/src -newer $W/plug/plugin.properties 2>&1)" ] || { $J/java -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -classpath $L3 -d $W/plug $G/src/{LateInfo,KeyMembers,StoredFields,NestedEntities,EntityProbe,OptimusEntities,DelayedInitBodies,AutoAsync}.scala && cp $G/res/plugin.properties $W/plug/ && touch $W/plug/plugin.properties; } || exit 1
$J/java -Xss16m -Xmx4g -cp $L3 dotty.tools.dotc.Main -color:never -Xplugin:$W/plug -P:entityprobe:optimus -P:entityprobe:loom -source:3.0-migration -Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq -language:implicitConversions,higherKinds,existentials,postfixOps,reflectiveCalls "$@" -classpath $CP -d $W/out @$W/srcs > $W/log 2>&1; r=$?
echo "priql Scala 3: exit $r errors=$(grep -cE '^-- .*Error: ' $W/log) $(grep -m1 -E 'Exception in thread|exception occurred' $W/log)"; [ $r = 0 ] || exit 1
grep '\.java$' $W/srcs > $W/jsrcs; $J/javac -nowarn -proc:none -cp $W/out:$CP -d $W/out @$W/jsrcs 2>&1 | grep -v '^Note'; echo "javac exit ${PIPESTATUS[0]}"
