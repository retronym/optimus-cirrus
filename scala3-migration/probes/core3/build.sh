# build.sh [extra dotc flags]: compile all of core, Scala and Java, with Scala 3 through every compiler phase, against the modules that deps.sh builds.
# Needs probes/corpus built by 2.13 in $S3_WORK or $REF_WORK, for source lists and the modules with no Scala. The sources are the repo's own, except that:
#   replaced.txt  lists files with a Scala 3 version in scala-3/, or that hold only Scala 2 macro implementations
#   imports of scala.reflect.runtime go to the reflection shim
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; R=$(git -C $H rev-parse --show-toplevel); C=$R/optimus/platform/projects/core/src/main; O=${REF_WORK:-$S}/corpus/out213
J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; W=$S/core3; L3=$(cat $S/corpus/libs-3.cp)
TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar)
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq
J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2)
bash $H/deps.sh || exit 1
D=; for m in $(ls $W/deps); do D=$D$W/deps/$m:; done; D=$D$O/stubs:$O/inputs:$O/entityagent:
mkdir -p $W/src
three() { $J/java -Xss16m -Xmx4g -cp $L3 dotty.tools.dotc.Main -color:never "$@"; }
# the sources to compile
find $W/src -type f -delete; (cd $C && find scala scala-2.13 java -name '*.scala' -o -name '*.java') | grep -vxFf <(sed 's/ *#.*//;/^$/d' $H/replaced.txt) > $W/list
(cd $C && tar cf - -T $W/list) | tar xf - -C $W/src
python3 $H/split.py core $W/src || exit 1
cp -R $H/scala-3 $W/src/; grep -rlE 'scala\.reflect\.runtime' $W/src | xargs sed -i 's/scala\.reflect\.runtime/optimus.reflect/g'
OUT=$W/out; mkdir -p $OUT; find $W/src -name '*.scala' -o -name '*.java' > $W/srcs
three -source:3.0-migration $Y -language:implicitConversions,higherKinds,existentials,postfixOps,reflectiveCalls "$@" -classpath $D$TQ:$L3:$J8 -d $OUT @$W/srcs > $W/log 2>&1; r=$?
echo "exit $r errors=$(grep -cE '^-- .*Error: ' $W/log) $(grep -m1 -E 'Exception in thread|exception occurred' $W/log)"
[ $r = 0 ] || exit 1; case " $* " in *-Ystop*) exit;; esac
X=; for p in java.base/jdk.internal.misc java.base/jdk.internal.vm java.management/sun.management java.base/sun.nio.ch; do X="$X --add-exports $p=ALL-UNNAMED"; done
grep '\.java$' $W/srcs > $W/jsrcs
$J/javac -nowarn -proc:none -XDignore.symbol.file $X -cp $OUT:$D$TQ:$L3 -d $OUT @$W/jsrcs > $W/jlog 2>&1
echo "javac exit $? $(grep -c 'error:' $W/jlog) errors"
# References that would fail only when run
$J/java -cp $(tr : '\n' < $S/corpus/libs-2.13.cp | grep -E '/asm-9' | head -1) $H/LinkCheck.java $OUT:$D$TQ:$L3:$J8 $OUT $(ls -d $W/deps/*)
