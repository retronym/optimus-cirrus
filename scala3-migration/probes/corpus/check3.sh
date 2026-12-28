# b3.sh <module> <mode: strict|mig> <deps...>: typecheck one module on Scala 3 against 2.13-built deps
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}; C=$S/corpus
export JAVA_HOME=~/.sdkman/candidates/java/21.0.12+1.1-tem; export PATH=$JAVA_HOME/bin:$PATH
m=$1; mode=$2; shift 2; CP=$(cat $C/libs-3.cp):$C/refl.jar; for d in "$@"; do CP="$C/out213/$d:$CP"; done
F=; [ $mode = mig ] && F=-source:3.0-migration
IMP=; case $m in annotations|scala_compat|spray_json|core_macro|inputs) ;; *) IMP=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq;; esac
O=$(mktemp -d $C/out3-$m-$mode-XXXX); L=$C/$m.3.$mode.log
[ -n "$PORT3" ] && CP="$PORT3:$CP"
java -Xss16m -Xmx3g -cp "$(cat $C/libs-3.cp)" dotty.tools.dotc.Main -color:never $F $IMP -language:implicitConversions,higherKinds,existentials,postfixOps,experimental.macros,reflectiveCalls -classpath "$CP" -Ystop-after:pickler -d $O @$C/$m.srcs > $L 2>&1
echo "$m $mode errors=$(grep -cE '^-- .*Error: ' $L) mig-warn=$(grep -c 'Migration Warning' $L) $(grep -m1 'Exception in thread' $L)"
