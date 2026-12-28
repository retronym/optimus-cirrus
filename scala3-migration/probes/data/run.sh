#!/bin/bash
# run.sh: what queries, the store and the node cache rely on, for the same sources compiled by 2.13 with the real plugin and by Scala 3 with the probe plugin.
#   Projected.scala  @projected, @reified, @fullTextSearch and mono-temporal entities: how the companions describe them, and the SQL that queries on the
#                    projected store turn into. Nothing is sent to a server.
#   Values.scala     equality, hash codes and interning of @embeddable and @stable values, @async lazy vals, and @impure methods called by nodes.
# Needs probes/platform-full in $S3_WORK, and the corpus in $REF_WORK or $S3_WORK. Exits 0 if the results match. About 30 seconds.
H=$(cd $(dirname $0) && pwd); export S3_WORK=${S3_WORK:?}; W=$S3_WORK/data; mkdir -p $W; rm -rf ${W:?}/{o2,o3}; mkdir $W/{o2,o3}
export J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2) PYTHONDONTWRITEBYTECODE=1
eval "$(cd $H/../platform-full && python3 -c "
from common import *
P2=':'.join([O+'/'+m for m in ('entityplugin','spray_json','utils','collections','alarms','scala_compat','annotations','stagingplugin','core_macro')]+[j for j in L2.split(':') if not any(x in j for x in ('scala-library','scala-reflect','scala-compiler'))])
print('L2='+L2);print('L3='+L3);print('Q='+Q);print('P2='+P2);print('C2='+W+'/out213/platform:'+cp213('platform'));print('C3='+W+'/out3/platform:'+cp3('platform'));print('IMPORTS='+IMPORTS);print('J='+J)")"
$J/java -Xss16m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ $IMPORTS -Xplugin:$P2 -P:entity:enableStaging:true -P:entity:loom:true -cp $C2 -d $W/o2 $H/*.scala > $W/2.log 2>&1 &
$J/java -Xss16m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn $IMPORTS -Xplugin:$Q/plug -P:entityprobe:optimus -P:entityprobe:loom -source:3.0-migration -Ycheck:all -classpath $C3 -d $W/o3 $H/*.scala > $W/3.log 2>&1 &
wait; grep -h -A3 'rror' $W/2.log $W/3.log | head -30
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
go() { for m in Projected Values; do timeout 90 $J/java -XX:+UseSerialGC -javaagent:$Q/agent.jar $OPENS -Doptimus.priql.projected.enable=true -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false \
  -cp $1:$2 optimus.platform.datatest.$m > $1.$m.raw 2>&1; grep '^###' $1.$m.raw; done > $1.txt; }
go $W/o2 $C2 & go $W/o3 $C3 & wait
grep -l 'safeTransform error' $W/*.raw && { echo 'the agent failed on a class'; exit 1; }
diff $W/o2.txt $W/o3.txt && [ $(wc -l < $W/o3.txt) = 31 ] && echo "identical, 31 results"
