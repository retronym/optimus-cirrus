# run.sh <rounds> <graph threads> [JMH arguments]: runs every variant once per round, in turn, each in a new JVM, and leaves JMH's results in $S3_WORK/perf/results.
# Set CHECK=-Dbench.skipCheck=false to print and compare what every case computes. Do not time such a run: the check itself changes the results.
S=${S3_WORK:?}; W=$S/perf; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; n=$1; t=$2; shift 2; mkdir -p $W/results
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
for r in $(seq $n); do for v in states loom scala3; do
  [ $v = states ] && mode="-Doptimus.loom.transformations=false -Doptimus.loom.compiler.level=0" || mode="-Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1"
  out=$W/results/${TAG:-t$t}.$v.$r
  $J/java -cp $(cat $W/$v.cp) org.openjdk.jmh.Main -f 1 -foe true -rf json -rff $out.json -jvmArgs "-Xms3g -Xmx3g -Xmn1g -Xss4m -javaagent:$W/agent.jar $OPENS $mode ${CHECK:--Dbench.skipCheck=true} -Doptimus.gthread.ideal=$t -Doptimus.graph.async.profiler=false" "$@" > $out.log 2>&1
  echo "round $r threads $t $v exit $? $(grep -h '^results' $out.log | sort -u | shasum | cut -c1-8) $(grep -hc '<failure>' $out.log) failures"
done; done
