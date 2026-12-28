#!/bin/bash
# run-warnings.sh: the message for lambdas that are not reified, on both compilers, against the trees that lack one. Run after run213.sh and run3.sh.
W=$(cd "$(dirname "$0")" && pwd); cd $W; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java; C2=$(cat ${S3_WORK:?}/corpus/libs-2.13.cp); C3=$(cat $S3_WORK/corpus/libs-3.cp)
rm -rf out-w; mkdir -p out-w/{213,3}
$J -Dpriql.warn=1 -Xss8m -cp $C2 scala.tools.nsc.Main -usejavacp -Xsource:3 -Wconf:any:s -cp out213/lib -d out-w/213 user/Queries.scala > out-w/213.log 2>&1 &
$J -Dpriql.warn=1 -Xss8m -cp $C3 dotty.tools.dotc.Main -color:never -usejavacp -cp out3/lib -d out-w/3 user/Queries.scala > out-w/3.log 2>&1 & wait
names(){ while read n; do sed -n ${n}p user/Queries.scala | grep -o 'add("[^"]*"' | cut -d'"' -f2; done | sort; }
grep 101002 out-w/213.log | grep -o 'Queries.scala:[0-9]*' | cut -d: -f2 | names > out-w/213.txt
grep -B4 101002 out-w/3.log | grep -o 'Queries.scala:[0-9]*' | cut -d: -f2 | names > out-w/3.txt
for t in 2.13 3; do python3 - tree-$t.txt <<'P' | sort > out-w/expect-$t.txt
import sys
for b in open(sys.argv[1]).read().split('### ')[1:]:
    if 'NOT REIFIED' in b: print(b.split('\n')[0])
P
done
echo "2.13: $(diff out-w/expect-2.13.txt out-w/213.txt && echo "messages for exactly the $(wc -l < out-w/213.txt) unreified cases")"; echo "3: $(diff out-w/expect-3.txt out-w/3.txt && echo "messages for exactly the $(wc -l < out-w/3.txt) unreified cases")"; cat out-w/3.txt
