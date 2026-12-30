# run.sh: what each compiler resolved in the same sources: each implicit with its type arguments, each member and overload, and each conversion between numbers. Scala 3's are read from TASTy files, 2.13's written by a compiler plugin.
#   cases.scala   small cases, some with a known difference. cases.expected lists those
#   Results       calls that give another result on Scala 3. The comparison has to report each of them
#   SortedMaps    maps a sorted map with the implicits of scala_compat, on both compilers. The order must be kept
#   modules       those that run.py lists. expected.txt has the known differences by pattern, with a count and one place for each. expected-obt.txt has those of the buildtool
# Exits 0 if there are no other differences. $S3_WORK/implicits/out/MODULE.diff has the current ones, one line per place. About a minute and a half, on several cores. See run.py for what it needs.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; export PYTHONDONTWRITEBYTECODE=1; W=$S/implicits; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java
L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); C2=${REF_WORK:-$S}/corpus/out213/scala_compat; C3=$S/core3/deps/scala_compat; D=$W/out; r=0
python3 $H/run.py > $W/run.log 2>&1 || { grep -vE 'exit 0, 0 errors|, 0 unreadable' $W/run.log; exit 1; }
T=$(mktemp -d $W/run.XXXX); mkdir -p $T/{2,3/3.0-migration,3/3.9}; cd $H; SRC="cases.scala Results.scala SortedMaps.scala"
for f in $D/*.2; do m=$(basename $f .2); python3 compare.py $f $D/$m.3 > $D/$m.diff 2> $D/$m.sum & done
$J -cp $L2 scala.tools.nsc.Main -nowarn -language:_ -Yrangepos -Xplugin:$W/plugin -P:implicitdump:$T/cases.2 -cp $C2:$L2 -d $T/2 $SRC &
for s in 3.0-migration 3.9; do { $J -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -source:$s -classpath $C3:$L3 -d $T/3/$s $SRC; $J -cp $W/main:$TQ:$L3 TastyImplicits $C3:$L3 $T/cases.$s=$T/3/$s > /dev/null; } & done; wait
for s in 3.0-migration 3.9; do echo "== -source:$s"; python3 compare.py $T/cases.2 $T/cases.$s 2>&1; done > $T/cases
diff $T/cases cases.expected && echo "cases: as expected" || r=1
run() { $J -cp $T/2:$C2:$L2 $1 | sed 's/^/2.13: /'; $J -cp $T/3/3.0-migration:$C3:$L3 $1 | sed 's/^/Scala 3: /'; }
{ run SortedMaps; run Results; $J -cp $T/3/3.9:$C3:$L3 Results | tail -1 | sed 's/^/-source:3.9: /'; } > $T/results 2>&1
diff $T/results results.expected && echo "SortedMaps, Results: as expected" || r=1
for f in $D/*.sum; do echo "$(basename $f .sum): $(cat $f)"; done > $W/summary; cat $W/summary
check() { local e=$1; shift; python3 compare.py --group "$@" > $T/known; diff $T/known $e && echo "$e: $(wc -l < $e) known patterns, no others" || r=1; }
check expected.txt $(ls $D/*.diff | grep -v /obt-)
[ -z "$OBT_PROBE" ] || check expected-obt.txt $D/obt-*.diff
exit $r
