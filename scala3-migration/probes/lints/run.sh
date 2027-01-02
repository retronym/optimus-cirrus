# run.sh: build the lints, check them against examples/, then rewrite rewrite/Before.scala with them and show that the
# result behaves the same on 2.13.18 and 3.9.0. Needs probes/corpus/resolve.sh run once with the same S3_WORK.
set -e
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}; W=$(mktemp -d $S/lints-run.XXXX)
J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java; L=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp)
mkdir $W/{plugin,ex,before,after2,after3,before3,tool}; cp $H/resources/* $W/plugin/
s2() { $J -Xss8m -cp $L scala.tools.nsc.Main -usejavacp -language:_ "$@"; }
s3() { $J -Xss8m -cp $L3 dotty.tools.dotc.Main -color:never -usejavacp -nowarn "$@"; }
s2 -nowarn -d $W/plugin $H/plugin/*.scala & s2 -nowarn -d $W/tool $H/rewrite/SerialVersionUIDs.scala & wait
LINT="-Yrangepos -Xsource:3 -Wconf:cat=scala3-migration:w -Xplugin:$W/plugin"

echo "== examples: every marked line reported, no other line"
s2 $LINT -d $W/ex $H/examples/Lints.scala > $W/ex.log 2>&1
diff <(grep -nE '// 204[0-9]+$' $H/examples/Lints.scala | sed -E 's/^([0-9]+):.*(204..)$/\1 \2/') \
     <(grep -oE ':[0-9]+: warning: \[204..' $W/ex.log | sed -E 's/:([0-9]+).*\[/\1 /' | sort -n) && echo "$(grep -c '\[204' $W/ex.log) of $(grep -cE '// 204[0-9]+$' $H/examples/Lints.scala) match"

echo "== references that resolve differently under Scala 3's rules"
res() { mkdir $W/r$1; s2 -Yrangepos -Xsource:3 $2 -Xplugin:$W/plugin -P:s3lint:resolved:$W/r$1.txt -d $W/r$1 $H/examples/Resolution.scala > /dev/null; }
res now & res then -Xsource-features:implicit-resolution,package-prefix-implicits & wait
diff <(sed "s|$H/||" $W/rnow.txt) <(sed "s|$H/||" $W/rthen.txt) || true

echo "== rewrite"
cp $H/rewrite/Before.scala $W/After.scala
s2 -nowarn -Xsource:3 -d $W/before $H/rewrite/Before.scala & s3 -d $W/before3 $H/rewrite/Before.scala > $W/before3.log 2>&1 || true & wait
s2 $LINT -P:s3lint:serial:$W/serial.txt -Ystop-after:refchecks $W/After.scala > /dev/null 2>&1
$J -cp $W/tool:$W/before:$L optimus.tools.SerialVersionUIDs $W/serial.txt
s2 $LINT -quickfix:any -Ystop-after:refchecks $W/After.scala > $W/fix.log 2>&1 || true
diff $H/rewrite/Before.scala $W/After.scala || true
s2 -nowarn -Xsource:3 -d $W/after2 $W/After.scala & s3 -d $W/after3 $W/After.scala & wait
run() { $J -cp $W/$1:$2 rw.Main > $W/$1.txt; }
run before $L & run after2 $L & run after3 $L3 & wait
echo "== before, on 2.13"; cat $W/before.txt
echo "== before, on Scala 3: $(grep -c Error $W/before3.log) errors"
cmp $W/before.txt $W/after2.txt && echo "2.13 unchanged by the rewrite"; cmp $W/before.txt $W/after3.txt && echo "Scala 3 same as 2.13"
$J -cp $W/after2:$L rw.Write $W/2.ser; $J -cp $W/after3:$L3 rw.Write $W/3.ser
echo "2.13 data read by Scala 3: $($J -cp $W/after3:$L3 rw.Read $W/2.ser)"; echo "Scala 3 data read by 2.13: $($J -cp $W/after2:$L rw.Read $W/3.ser)"
