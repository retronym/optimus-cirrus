#!/bin/bash
# after run213.sh, run3.sh, run3t.sh: anonymous-class rows. user-row = `new Row {`, user-plain = unchanged `new {`
W=$(cd "$(dirname "$0")" && pwd); cd $W; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java; C2=$(cat ${S3_WORK:?}/corpus/libs-2.13.cp); C3=$(cat ${S3_WORK:?}/corpus/libs-3.cp)
for t in 3:row:RowQ 3t:plain:PlainQ 3t:plain:GroupQ; do IFS=: read o v m <<<"$t"; d=user-$v; mkdir -p out213/$d out$o/$d
$J -cp $C2 scala.tools.nsc.Main -usejavacp -language:reflectiveCalls -Xsource:3 -Wconf:any:s -cp out213/lib:out213/user -d out213/$d $d/*.scala
$J -cp $C3 dotty.tools.dotc.Main -color:never -usejavacp -nowarn -cp out$o/lib:out$o/user -d out$o/$d $d/*.scala
$J -cp out213/lib:out213/user:out213/$d:$C2 user.$m > tree-2.13-$m.txt; $J -cp out$o/lib:out$o/user:out$o/$d:$C3 user.$m > tree-$o-$m.txt
echo "== $m"; diff tree-2.13-$m.txt tree-$o-$m.txt; done
