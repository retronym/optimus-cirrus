# run.sh: which implicit each compiler resolved at each call, with its type arguments. Scala 3's are read from TASTy files, 2.13's written by a compiler plugin.
#   cases.scala   small cases, some with a known difference. cases.expected lists those
#   SortedMaps    maps a sorted map with the implicits of scala_compat, on both compilers. The order must be kept
#   modules       those that run.py lists. expected.txt has the known differences, expected-obt.txt those of the buildtool
# Exits 0 if there are no other differences. $S3_WORK/implicits/out/MODULE.diff has the current ones. About a minute. See run.py for what it needs.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; export PYTHONDONTWRITEBYTECODE=1; W=$S/implicits; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java
L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); C2=${REF_WORK:-$S}/corpus/out213/scala_compat; C3=$S/core3/deps/scala_compat; r=0
python3 $H/run.py > $W/run.log 2>&1 || { grep -vE 'exit 0, 0 errors|, 0 unreadable' $W/run.log; exit 1; }
T=$(mktemp -d $W/run.XXXX); mkdir $T/{2,3,m2,m3}; cd $H
$J -cp $L2 scala.tools.nsc.Main -usejavacp -nowarn -language:_ -Yrangepos -Xplugin:$W/plugin -P:implicitdump:$T/cases.2 -Ystop-after:implicitdump -d $T/2 cases.scala &
for s in 3.0-migration 3.9; do mkdir $T/3/$s; $J -cp $L3 dotty.tools.dotc.Main -color:never -usejavacp -nowarn -source:$s -d $T/3/$s cases.scala & done
$J -cp $L2 scala.tools.nsc.Main -nowarn -cp $C2:$L2 -d $T/m2 SortedMaps.scala & $J -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -classpath $C3:$L3 -d $T/m3 SortedMaps.scala & wait
for s in 3.0-migration 3.9; do $J -cp $W/main:$TQ:$L3 TastyImplicits $L3 $T/cases.$s=$T/3/$s > /dev/null; echo "== -source:$s"; python3 compare.py $T/cases.2 $T/cases.$s 2>&1; done > $T/cases
diff $T/cases cases.expected && echo "cases: as expected" || r=1
{ $J -cp $T/m2:$C2:$L2 SortedMaps | sed 's/^/2.13: /'; $J -cp $T/m3:$C3:$L3 SortedMaps | sed 's/^/Scala 3: /'; } > $T/sorted 2>&1
diff $T/sorted - << 'END' && echo "SortedMaps: as expected" || r=1
2.13: TreeMap: k0 k1 k2 k3 k4 k5 k6 k7 k8
2.13: no Ordering: Iterable of 9
Scala 3: TreeMap: k0 k1 k2 k3 k4 k5 k6 k7 k8
Scala 3: no Ordering: Map of 2
END
D=$W/out; for f in $D/*.2; do m=$(basename $f .2); echo "$m: $(python3 compare.py $f $D/$m.3 2>&1 > $D/$m.diff)"; done > $W/summary; cat $W/summary
known() { for f in "$@"; do sed "s/^/$(basename $f .diff) | /" $f; done; }
known $(ls $D/*.diff | grep -v /obt-) > $T/known; diff $T/known expected.txt && echo "$(wc -l < expected.txt) known differences, no others" || r=1
[ -z "$OBT_PROBE" ] || { known $D/obt-*.diff > $T/known; diff $T/known expected-obt.txt && echo "buildtool: $(wc -l < expected-obt.txt) known differences, no others" || r=1; }
exit $r
