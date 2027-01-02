# run.sh: compile one source with 2.13.18 and 3.9.0 and diff what it prints. The third run puts the 2.13
# classes on the Scala 3 library, which separates compiler differences from library differences.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; W=$(mktemp -d $S/behaviour.XXXX); J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java
L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); mkdir $W/{s2,s2x,s3}
$J -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -usejavacp -d $W/s2 $H/Behaviour.scala &
$J -Xss8m -cp $L2 scala.tools.nsc.Main -usejavacp -Xsource:3-cross -Xlint -Wnumeric-widen -Wconf:any:w -d $W/s2x $H/Behaviour.scala > $W/2x.log 2>&1 &
$J -Xss8m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -usejavacp -d $W/s3 $H/Behaviour.scala & wait
$J -cp $W/s2:$L2 b.Behaviour > $W/2.txt; $J -cp $W/s3:$L3 b.Behaviour > $W/3.txt; $J -cp $W/s2:$L3 b.Behaviour > $W/2on3.txt
echo "== library only (2.13 classes on the 3.9 library)"; diff $W/2.txt $W/2on3.txt && echo identical
echo "== compiler and library"; diff $W/2.txt $W/3.txt
echo "== differences that remain when 2.13 uses -Xsource:3-cross"; $J -cp $W/s2x:$L2 b.Behaviour > $W/2x.txt; diff $W/2x.txt $W/3.txt
echo "== what 2.13 reports under -Xsource:3-cross with numeric lints"; grep -E "warning|error" $W/2x.log | sed "s/.*Behaviour.scala/Behaviour.scala/" | sort | uniq -c | sort -rn | head -40
echo "$(wc -l < $W/2.txt) checks"
