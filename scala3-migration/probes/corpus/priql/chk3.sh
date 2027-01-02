# chk3.sh <tag> <srcs> <colon classpath prefix> 
export JAVA_HOME=~/.sdkman/candidates/java/21.0.12+1.1-tem; W=${S3_WORK:?}/above; S=${S3_WORK:?}
O=$(mktemp -d $W/o3-$1-XXXX); L=$W/$1.log
$JAVA_HOME/bin/java -Xss16m -Xmx4g -cp "$(cat $W/libs-3.cp)" dotty.tools.dotc.Main -color:never -source:3.0-migration -Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq -language:implicitConversions,higherKinds,existentials,postfixOps,experimental.macros,reflectiveCalls -classpath "$3:$(cat $W/libs-3.cp):$S/corpus/refl.jar" -Ystop-after:pickler -d $O @$2 > $L 2>&1
echo "$1 errors=$(grep -cE '^-- .*Error: ' $L) $(grep -m1 'Exception in thread' $L)"
