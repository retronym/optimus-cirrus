#!/bin/bash
# run-variants.sh: node variants of query methods, chosen by a plugin phase or by the macro, against the 2.13 trees. Run after run213.sh and run3.sh.
W=$(cd "$(dirname "$0")" && pwd); cd $W; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java; C2=$(cat ${S3_WORK:?}/corpus/libs-2.13.cp); C3=$(cat $S3_WORK/corpus/libs-3.cp)
D="$J -Xss8m -cp $C3 dotty.tools.dotc.Main -color:never -usejavacp -nowarn"
rm -rf out-v; mkdir -p out-v/{213,none,plugin,macro,plug}
$J -cp $C2 scala.tools.nsc.Main -usejavacp -Xsource:3 -Wconf:any:s -cp out213/lib -d out-v/213 user-node/*.scala && $J -cp out213/lib:out-v/213:$C2 user.NodeMain > tree-v-213.txt
$D -d out-v/plug plugin/AsyncVariants.scala && cp plugin/res/plugin.properties out-v/plug/ || exit 1
v(){ local k=$1; shift; $J -Xss8m $DBG -cp $C3 "$@" -d out-v/$k user-node/*.scala && $J -cp out3/lib:out-v/$k:$C3 user.NodeMain > tree-v-$k.txt; }
M="dotty.tools.dotc.Main -color:never -usejavacp -nowarn -cp out3/lib"
v none $M & v plugin $M -Xplugin:out-v/plug -Ycheck:optimus_autoasync & v macro -Dpriql.variant=macro $M & wait
for k in none plugin macro; do echo "== $k: trees and results against 2.13: $(python3 cmp.py tree-v-213.txt tree-v-$k.txt | tail -1)"; python3 variants.py out-v/$k > out-v/$k.txt; done
for k in plugin macro; do echo "== $k against the real entity plugin on 2.13 (expected-variants.txt; < is the plugin)"; diff expected-variants.txt out-v/$k.txt && echo same; done
