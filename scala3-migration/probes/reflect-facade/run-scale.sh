# run-scale.sh WORKDIR: read every class of core (built by 2.13) with scala-reflect and with the facade, and compare.
# WORKDIR is printed by run.sh. Core's classes go before common/Stubs.scala's, which reuse some of their names. Also times one and eight threads.
W=$1; S=${S3_WORK:?}; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java; O=$S/corpus/out213; L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp)
D=$(for m in stubs alarms annotations scala_compat collections spray_json stagingplugin core_macro inputs utils breadcrumbs core_config debugger gsf_breadcrumbs instrumentation core entityagent; do printf "$O/$m:"; done)
TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar)
# Core refers to scala.reflect.api, which the Scala 3 class path lacks.
R=$(tr ':' '\n' <<< $L2 | grep -E '/scala-(reflect|compiler)-' | paste -sd: -)
F=$W/s3:$D$W/3:$W/f3:$TQ:$L3:$R
echo "== scala-reflect"; $J -Xmx3g -Xss8m -cp $W/s2:$D$W/2:$L2 optimus.t.Scale $O/core 1 2>&1 > $W/c2.txt | tail -1
echo "== facade"; $J -Xmx3g -Xss8m -cp $F optimus.t.Scale $O/core 1 2>&1 > $W/c3.txt | tail -1
for i in 1 2 3; do $J -Xmx3g -Xss8m -cp $F optimus.t.Scale $O/core 8 2>&1 > $W/c8.$i.txt | tail -1; echo "   $(diff $W/c3.txt $W/c8.$i.txt | grep -c '^<') answers changed with 8 threads"; done
echo "== of $(grep -c ' => ' $W/c2.txt) classes ($(grep -c ^SKIPPED $W/c2.txt) more do not load), $(diff $W/c2.txt $W/c3.txt | grep -c '^<') differ"
python3 $(dirname $0)/classify.py $W
