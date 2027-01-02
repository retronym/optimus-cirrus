# run-counter.sh: the DAL round trip of probes/platform-full on 2.13, with the agent's inventory of Scala reflection (ScalaReflectionCounter) on and off.
# Runs its unit test, checks that the results stay the same, and prints what the inventory found and what it costs.
# Run platform-full/run.sh first, with the same $S3_WORK and $REF_WORK. Exits 0 if the results are the same and something was counted.
H=$(cd $(dirname $0) && pwd); export S3_WORK=${S3_WORK:?} PYTHONDONTWRITEBYTECODE=1 J8=x; W=$(mktemp -d $S3_WORK/counter.XXXX); J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; R=$H/../platform-full/roundtrip
eval "$(cd $H/../platform-full && python3 -c "
from common import *
print(f'C={W}/out213/platform_profiler:{cp213(\"platform_profiler\")} AGENT={O}/entityagent L2={L2}')")"
printf 'Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > $W/m.mf; $J/jar cfm $W/agent.jar $W/m.mf -C $AGENT .
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
JU=$(coursier fetch -p junit:junit:4.13.2); mkdir $W/test
$J/java -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -cp $C:$JU -d $W/test $H/../../../optimus/platform/projects/core/src/test/scala-2.13/optimus/interception/ScalaReflectionCounterTest.scala &&
  $J/java -cp $W/test:$C:$JU org.junit.runner.JUnitCore optimus.interception.ScalaReflectionCounterTest > $W/test.log 2>&1 || { cat $W/test.log; exit 1; }
grep ^OK $W/test.log
go() { n=$1; shift; s=$(date +%s%N); timeout 90 $J/java -XX:+UseSerialGC -javaagent:$W/agent.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false "$@" -cp $S3_WORK/platform-full/t/roundtrip.213:$R:$C optimus.dalroundtrip.Main > $W/$n.raw 2>&1
  echo "$n $(( ($(date +%s%N) - s) / 1000000 )) ms"; grep '^###' $W/$n.raw > $W/$n.txt; }
for i in 1 2; do go off; go on -Doptimus.monitor.scalaReflection=$W/uses; done
grep 'safeTransform error\|not counted' $W/on.raw && exit 1
[ -s $W/off.txt ] && diff $W/off.txt $W/on.txt && echo "$(wc -l < $W/on.txt) results, the same with and without" || exit 1
python3 - $(ls $W/uses/*.csv | head -1) <<'P'
import csv, sys, collections
rows = list(csv.DictReader(open(sys.argv[1])))
for r in rows: r["count"] = int(r["count"])
print(len(rows), "uses in", len({r["class"] for r in rows}), "classes,", sum(r["count"] > 0 for r in rows), "of them ran")
for k, rs in sorted(collections.Counter((r["kind"], r["count"] > 0) for r in rows).items()): print(" ", *k, rs)
by = collections.Counter()
for r in rows: by[r["class"].split("$")[0]] += r["count"] * (r["kind"] == "OTHER")
for c, n in by.most_common(12): print(f"  {n:7} {c}")
sys.exit(not any(r["count"] for r in rows))
P
