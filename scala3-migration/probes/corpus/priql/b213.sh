# b213.sh <module> <deps...>  uses the entity plugin (PLUG=entity) or staging; output to W/out213
export JAVA_HOME=~/.sdkman/candidates/java/21.0.12+1.1-tem; PATH=$JAVA_HOME/bin:$PATH; W=${S3_WORK:?}/above; S=${S3_WORK:?}; R=$(git -C $(dirname $0) rev-parse --show-toplevel)/optimus/platform/projects
m=$1; shift; O=$W/out213/$m; mkdir -p $O; o=$S/corpus/out213
find $R/$m -path '*/src/main/*' \( -name '*.scala' -o -name '*.java' \) | grep -vE 'scala-2\.12|/resources/' > $W/$m.srcs
[ -d $W/$m-proto ] && find $W/$m-proto -name '*.java' >> $W/$m.srcs
CP=$(cat $S/corpus/libs-2.13.cp); for d in "$@"; do CP="$W/out213/$d:$CP"; done; CP="$W/stubs2:$(cat $W/deps):$W/snap/entityplugin:$CP"
java -Xss8m -Xmx4g -cp "$(cat $S/corpus/libs-2.13.cp)" scala.tools.nsc.Main -nowarn -Xmaxerrs 2000 -language:_ -Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq -Xplugin:$W/snap/entityplugin:$(cat $W/deps):$(tr : "\n" < $S/corpus/libs-2.13.cp | grep -vE "scala-(library|reflect|compiler)" | paste -sd:) -P:entity:enableStaging:true $X -cp "$CP" -d $O @$W/$m.srcs > $W/$m.213.log 2>&1; r=$?
echo "$m scalac rc=$r errors=$(grep -c 'error:' $W/$m.213.log)"
[ $r = 0 ] && grep '\.java$' $W/$m.srcs > $W/$m.jsrcs && javac -nowarn -proc:none -cp "$O:$CP" -d $O @$W/$m.jsrcs 2>&1 | tail -5
