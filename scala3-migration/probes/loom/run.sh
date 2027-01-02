# run.sh: the same entities compiled by scalac with the real plugin (ref/) and by Scala 3 with
# hand-written plugin output (scala3/), run through the entityagent loom transform. setup.sh lists what must be built first.
. $(dirname $0)/setup.sh
scalacPlugin -d $W/ref $H/ref/*.scala & scala3c -d $W/s3 $H/scala3/*.scala; wait
scalac -cp $W/ref:$W/common:$W/agent:$D -d $W/main $H/main/Main.scala
set +e; M=loomprobe.Main; go ref agent $M "" & go s3 agent $M "" & wait; go ref agent3 $M "" & go s3 agent3 $M "" & wait
echo "== reference (scalac, stock agent)"; cat $W/ref.agent.out
cmp_ "scalac: stock agent vs patched agent" ref.agent ref.agent3
cmp_ "stock agent: scalac vs Scala 3" ref.agent s3.agent
cmp_ "patched agent: scalac vs Scala 3" ref.agent3 s3.agent3
for v in ref:agent s3:agent s3:agent3; do echo "== adapter output ${v/:/, }"; $J/java -cp $W/inspect:$W/${v#*:}:$D optimus.graph.loom.Inspect $W/${v%:*}/loomprobe/{Foo,Bar}.class | grep lambda; done
