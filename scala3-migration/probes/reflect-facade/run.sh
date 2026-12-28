# run.sh: compile the repo's DAL schema code against scala-reflect (2.13) and against the TASTy facade (3.9.0), changing
# only its imports and two lines that Scala 3 rejects for other reasons, and compare what it says about the same classes. The third run has the facade read 2.13's class files.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; R=$(git -C $H rev-parse --show-toplevel); W=$(mktemp -d $S/facade.XXXX); J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java
A=$S/corpus/out213/annotations; L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp)
TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar)
mkdir $W/{src,2,3,f3,m2,m3,s2,s3}
for f in $R/optimus/platform/projects/platform/src/main/scala/optimus/platform/util/dalschema/*.scala; do
  sed -E 's/scala\.reflect\.runtime/optimus.reflect/g; /import optimus.scalacompat.collection/d
    s/TypeClassInfo private \(/TypeClassInfo (/; s/\{ s: Symbol =>/{ (s: Symbol) =>/' $f > $W/src/$(basename $f); done
M=$R/optimus/platform/projects/reflect/src/main
two() { $J -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -usejavacp -language:_ "$@"; }
three() { $J -Xss8m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -usejavacp "$@"; }
( two -cp $A:$L2 -d $W/2 $M/scala-2.13/optimus/reflect/*.scala $H/common/*.scala; two -cp $W/2:$A:$L2 -d $W/m2 $H/model/*.scala
  two -cp $W/m2:$W/2:$A:$L2 -d $W/s2 $W/src/*.scala $H/test/*.scala $H/test-2.13/*.scala; $J -cp $W/s2:$W/m2:$W/2:$A:$L2 optimus.t.Dump > $W/2.txt 2> $W/2.err; $J -cp $W/s2:$W/m2:$W/2:$A:$L2 optimus.t.Ops > $W/ops2.txt ) &
( three -classpath $TQ:$L3 -d $W/f3 $M/scala-3/optimus/reflect/*.scala && three -classpath $W/f3:$TQ:$A:$L3 -d $W/3 $H/common/*.scala && three -classpath $W/3:$W/f3:$A:$L3 -d $W/m3 $H/model/*.scala &&
  three -classpath $W/m3:$W/3:$W/f3:$TQ:$A:$L3 -d $W/s3 $W/src/*.scala $H/test/*.scala $H/test-3/*.scala && $J -cp $W/s3:$W/m3:$W/3:$W/f3:$TQ:$A:$L3 optimus.t.Dump > $W/3.txt 2> $W/3.err && $J -cp $W/s3:$W/m3:$W/3:$W/f3:$TQ:$A:$L3 optimus.t.Ops > $W/ops3.txt ) &
JU=$(find ~/Library/Caches/Coursier -name 'junit-4*.jar' | grep -v sources | tail -1):$(find ~/Library/Caches/Coursier -name 'hamcrest-core-1.3.jar' | head -1); wait; mkdir $W/{t2,t3}
two -cp $W/2:$JU:$L2 -d $W/t2 $M/../test/scala/optimus/reflect/*.scala && $J -cp $W/t2:$W/2:$JU:$L2 org.junit.runner.JUnitCore optimus.reflect.CurrentMirrorTest > $W/loader2.txt &
three -classpath $W/f3:$TQ:$JU:$L3 -d $W/t3 $M/../test/scala/optimus/reflect/*.scala && $J -cp $W/t3:$W/f3:$TQ:$JU:$L3 org.junit.runner.JUnitCore optimus.reflect.CurrentMirrorTest > $W/loader3.txt &
wait; for r in 2 3; do grep -q "^OK" $W/loader$r.txt || { echo "class loader test $r failed"; cat $W/loader$r.txt; exit 1; }; done
for r in 2 3; do [ -s $W/$r.txt ] || { echo "run $r produced nothing"; tail -5 $W/$r.err 2>/dev/null; exit 1; }; done
$J -cp $W/s3:$W/m2:$W/3:$W/f3:$TQ:$A:$L3 optimus.t.Dump > $W/32.txt 2> $W/32.err
echo "work dir $W"; echo "== changes to the schema code: $(grep -rhc 'optimus.reflect' $W/src | paste -sd+ | bc) import lines"
echo "== $(wc -l < $W/2.txt) answers; facade on Scala 3 classes: $(diff $W/2.txt $W/3.txt | grep -c '^<') differ"; diff $W/2.txt $W/3.txt | grep '^[<>]'
echo "== facade on 2.13 classes: $(diff $W/2.txt $W/32.txt | grep -c '^<') differ"; diff $W/2.txt $W/32.txt | grep '^[<>]'
echo "== $(wc -l < $W/ops2.txt) operations the schema code does not use: $(diff $W/ops2.txt $W/ops3.txt | grep -c '^<') differ"; diff $W/ops2.txt $W/ops3.txt | grep '^[<>]'
tail -n 3 $W/*.err
