# build.sh [extra dotc flags]: compile all of core, Scala and Java, with Scala 3 against dependencies built by 2.13, through every compiler phase.
# Needs probes/corpus built through core in $S3_WORK. The sources are the repo's own, except that:
#   replaced.txt  lists files with a Scala 3 version in scala-3/, or that hold only Scala 2 macro implementations
#   imports of scala.reflect.runtime go to the reflection shim
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; R=$(git -C $H rev-parse --show-toplevel); C=$R/optimus/platform/projects/core/src/main; O=${REF_WORK:-$S}/corpus/out213
J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; W=$S/core3; L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); REFL=$S/corpus/refl.jar
TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar)
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq
J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2)
D=; for m in stubs alarms annotations stagingplugin scala_compat collections spray_json core_macro inputs utils breadcrumbs core_config debugger gsf_breadcrumbs instrumentation entityagent; do D=$D$O/$m:; done
mkdir -p $W/{shim,compat,port,src,portsrc}
three() { $J/java -Xss16m -Xmx4g -cp $L3 dotty.tools.dotc.Main -color:never "$@"; }
P=$R/optimus/platform/projects
# the sources to compile
find $W/src $W/portsrc -type f -delete; (cd $C && find scala scala-2.13 java -name '*.scala' -o -name '*.java') | grep -vxFf <(sed 's/ *#.*//;/^$/d' $H/replaced.txt) > $W/list
(cd $C && tar cf - -T $W/list) | tar xf - -C $W/src
cp $P/breadcrumbs/src/main/scala/optimus/breadcrumbs/Breadcrumbs.scala $P/utils/src/main/scala/optimus/utils/{MiscUtils,StringTyping}.scala $W/portsrc/
python3 $H/split.py $W/src $W/portsrc || exit 1
cp -R $H/scala-3 $W/src/; grep -rlE 'scala\.reflect\.runtime' $W/src | xargs sed -i 's/scala\.reflect\.runtime/optimus.reflect/g'
# what core needs from other modules, once: the shim, macros ported to Scala 3, and scala_compat with its corrected alias
SHIM=${SHIM_SRC:-$(dirname $H)/reflect-facade/scala-3}
if [ ! -f $W/port/ok ] || [ -n "$(find $SHIM $H/port-3 $H/split.py $(dirname $H)/corpus/port3 -name '*.*' -newer $W/port/ok)" ]; then
  rm -f $W/port/ok; find $W/{shim,compat,port} -type f -delete   # no classes left from an earlier build
  $J/java -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ -cp $D$L2 -d $W/compat $P/scala_compat/src/main/scala-2.13/optimus/scalacompat/collection/package.scala &
  three -nowarn -classpath $TQ:$L3 -d $W/shim $SHIM/*.scala || exit 1; wait
  # two passes: a macro is loaded from the class path, where the 2.13 build of the same class would be found instead
  port() { three -nowarn -source:3.0-migration $Y -language:implicitConversions -classpath $W/port:$W/compat:$D$L3:$REFL -d $W/port "$@"; }
  port $(dirname $H)/corpus/port3/*.scala $H/port-3/*.scala && port $W/portsrc/*.scala && touch $W/port/ok || exit 1
fi
OUT=$W/out; mkdir -p $OUT; find $W/src -name '*.scala' -o -name '*.java' > $W/srcs
three -source:3.0-migration $Y -language:implicitConversions,higherKinds,existentials,postfixOps,reflectiveCalls "$@" -classpath $W/port:$W/compat:$W/shim:$TQ:$D$L3:$J8:$REFL -d $OUT @$W/srcs > $W/log 2>&1; r=$?
echo "exit $r errors=$(grep -cE '^-- .*Error: ' $W/log) $(grep -m1 -E 'Exception in thread|exception occurred' $W/log)"
[ $r = 0 ] || exit 1; case " $* " in *-Ystop*) exit;; esac
X=; for p in java.base/jdk.internal.misc java.base/jdk.internal.vm java.management/sun.management java.base/sun.nio.ch; do X="$X --add-exports $p=ALL-UNNAMED"; done
grep '\.java$' $W/srcs > $W/jsrcs
$J/javac -nowarn -proc:none -XDignore.symbol.file $X -cp $OUT:$W/port:$W/compat:$W/shim:$TQ:$D$L3:$REFL -d $OUT @$W/jsrcs > $W/jlog 2>&1
echo "javac exit $? $(grep -c 'error:' $W/jlog) errors"
# References that would fail only when run: 2.13-built classes and Scala 3's view of them can differ in erasure
$J/java -cp $(tr : '\n' < $S/corpus/libs-2.13.cp | grep -E '/asm-9' | head -1) $H/LinkCheck.java $OUT:$W/port:$W/compat:$W/shim:$D$TQ:$L3:$J8 $OUT $W/port $W/shim
