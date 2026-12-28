# run-gaps.sh: like run.sh, for tweaks, @async, vals, exposeArgTypes, @nodeSyncLift, lambda serialization,
# lambdas for non-serializable traits, and virtual threads. setup.sh lists what must be built first.
. $(dirname $0)/setup.sh
scalac $Y -cp $W/common:$W/agent:$D -d $W/common $H/gaps/common/*.scala
scala3c -d $W/s3 $H/gaps/scala3/*.scala & scalacPlugin -d $W/ref $H/gaps/ref/*.scala; wait $!
scalac -cp $W/ref:$W/common:$W/agent:$D -d $W/main $H/gaps/main/*.scala
# Two carrier threads, so that blocked bodies only make progress if they release their carrier.
VT="-Doptimus.graph.useVirtualThreads=true -Djdk.virtualThreadScheduler.parallelism=2 -Djdk.virtualThreadScheduler.maxPoolSize=2"
set +e; M=loomprobe.GapsMain
for b in ref s3; do go $b agent $M .gaps & go $b agent3 $M .gaps & done; wait
for b in ref s3; do go $b agent3 $M .vt $VT -Xbootclasspath/a:$H/gaps/vt & go $b agent3 $M .vt-nohelpers $VT & done; wait
echo "== reference (scalac, patched agent)"; cat $W/ref.agent3.gaps.out
cmp_ "scalac: stock agent vs patched agent" ref.agent.gaps ref.agent3.gaps
cmp_ "Scala 3: stock agent vs patched agent" s3.agent.gaps s3.agent3.gaps
cmp_ "patched agent: scalac vs Scala 3" ref.agent3.gaps s3.agent3.gaps
cmp_ "scalac: platform threads vs virtual threads" ref.agent3.gaps ref.agent3.vt
cmp_ "virtual threads: scalac vs Scala 3" ref.agent3.vt s3.agent3.vt
cmp_ "virtual threads without vt_helpers.sc: scalac vs Scala 3" ref.agent3.vt-nohelpers s3.agent3.vt-nohelpers
for v in ref s3; do echo "== lambda names, $v"; $J/java -cp $W/inspect:$W/agent3:$D optimus.graph.loom.Inspect $W/$v/loomprobe/Gaps.class | grep 'lambda.*\(sam\|lambdaKinds\|serialized\|lift\)'; done
