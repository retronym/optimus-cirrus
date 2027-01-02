# run.sh: data written by a process built with one compiler and read by a process built with the other, through Java serialization and the protobuf form of queries.
# Also compares the serialVersionUID of every serializable class of the two builds. Needs probes/platform-full, and $REF_WORK and $J8 as there. About a minute.
H=$(cd $(dirname $0) && pwd); export S3_WORK=${S3_WORK:?} PYTHONDONTWRITEBYTECODE=1; W=$S3_WORK/exchange; mkdir -p $W; cd $W; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin
export J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2)
eval "$(cd $H/../platform-full && python3 - <<'P'
from common import *
import shlex
v=lambda k,x: print(k+'='+shlex.quote(x))
v('C2',W+'/out213/platform_profiler:'+cp213('platform_profiler')); v('C3',W+'/out3/platform_profiler:'+cp3('platform_profiler')); v('L2',L2); v('L3',L3); v('Q',Q); v('IMPORTS',IMPORTS); v('AGENT',O+'/entityagent')
v('P2',':'.join([O+'/'+m for m in 'entityplugin spray_json utils collections alarms scala_compat annotations stagingplugin core_macro'.split()]+[x for x in L2.split(':') if not re.search(r'scala-(library|reflect|compiler)',x)]))
v('M2',' '.join([W+'/out213/'+m for m in DEPS]+[Q+'/out213',O+'/core',O+'/utils',O+'/collections'])); v('M3',' '.join([W+'/out3/'+m for m in DEPS]+[Q+'/out',C+'/out',C+'/deps/utils',C+'/deps/collections']))
P
)"
rm -rf a c data; mkdir -p a c lib2 lib3 t; printf 'Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > m.mf; $J/jar cfm agent.jar m.mf -C $AGENT .
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.io=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
JVM="$J/java -XX:+UseSerialGC -javaagent:agent.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false"
$J/java -Xss16m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ -Ymacro-annotations $IMPORTS -Xplugin:$P2 -P:entity:enableStaging:true -P:entity:loom:true -cp $C2 -d a $H/main/*.scala & p=$!
{ $J/java -Xss16m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn $IMPORTS -Xplugin:$Q/plug -P:entityprobe:optimus -P:entityprobe:loom -source:3.0-migration -language:implicitConversions,higherKinds,existentials,postfixOps -Ycheck:all -classpath $C3 -d c $H/main/*.scala | grep -v '^checking'; [ ${PIPESTATUS[0]} = 0 ]; } & q=$!
$J/javac -d t $H/Suids.java; for v in 2 3; do eval "L=\$L$v"; for x in $(tr : '\n' <<< $L | grep scala-library); do (cd lib$v && unzip -qo $x 'scala/*'); done; done
suids() { eval "C=\$C$1; M=\$M$1; L=\$L$1"; $JVM -cp t:$C Suids $M 2>/dev/null | grep -P '\t.*\t' > s$1; $J/java -cp t:$L Suids lib$1 > l$1; }; suids 2 & n2=$!; suids 3 & n3=$!
wait $p && wait $q || exit 1
go() { eval "C=\$C$1"; [ $1 = 2 ] && d=a || d=c; timeout 90 $JVM -cp $d:$C optimus.exchange.Main $2 data/$3 > $4.raw 2>&1; grep '^###' $4.raw > $4.txt; }
go 2 write 2 w2 & a=$!; go 3 write 3 w3; wait $a; ps=
for r in "2 read 2 r22" "3 read 2 r23" "2 read 3 r32" "3 read 3 r33" "3 lenient 2 n23" "2 lenient 3 n32"; do go $r & ps="$ps $!"; done; wait $ps $n2 $n3
python3 $H/compare.py $H/expected.txt; r=$?; echo '== library'; python3 $H/suids.py l2 l3 $V; echo "== optimus"; python3 $H/suids.py s2 s3 $V; exit $r
