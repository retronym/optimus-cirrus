# measure.sh <module>...: count stock and s3lint reports in repo modules, and references that resolve differently under
# Scala 3's rules. Needs probes/corpus built with the same S3_WORK, and the staging plugin set up as in probes/loom/run.sh.
# SRC may name another checkout to measure. Writes <module>.{log,resolved.diff} to $OUT.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; R=$(git -C $H rev-parse --show-toplevel); SRC=${SRC:-$R}; OUT=${OUT:-$(mktemp -d $S/lints-measure.XXXX)}
J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java; O=$S/corpus/out213; L=$(cat $S/corpus/libs-2.13.cp); echo "output in $OUT"; mkdir -p $OUT/plugin; cp $H/resources/* $OUT/plugin/
$J -Xss8m -cp $L scala.tools.nsc.Main -usejavacp -nowarn -language:_ -d $OUT/plugin $H/plugin/*.scala
STAGE="-Xplugin:$O/stagingplugin:$O/alarms:$O/scala_compat:$O/annotations"
one() { m=$1; D=; for x in $(ls $O); do [ $x = $m ] || D=$D$O/$x:; done; X="$STAGE"
  case $m in alarms|scala_compat|core_macro) I=;; spray_json) I=; X=;; *) I=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq;; esac
  sed "s|^$R/|$SRC/|" $S/corpus/$m.srcs > $OUT/$m.srcs
  c() { t=$1; shift; $J -Xss8m -Xmx3g -cp $L scala.tools.nsc.Main -language:_ -Ymacro-annotations -Yrangepos $I $X -Xplugin:$OUT/plugin -P:s3lint:resolved:$OUT/$m.$t -Xsource:3 -Wconf:any:warning-verbose -Xmaxwarns 200000 -Ystop-after:refchecks "$@" -cp $D$L -d $OUT/plugin @$OUT/$m.srcs; }
  c now -Xlint:-missing-interpolator,_ -Wnumeric-widen > $OUT/$m.log 2>&1
  c then -Xsource-features:implicit-resolution > $OUT/$m.then.log 2>&1
  diff $OUT/$m.now $OUT/$m.then > $OUT/$m.resolved.diff
  echo "$m: $(grep -cE ': error: ' $OUT/$m.log) errors, $(grep -c '^<' $OUT/$m.resolved.diff) of $(wc -l < $OUT/$m.now) references resolve differently, $(grep -cE ': error: ' $OUT/$m.then.log) errors under the new rules"; }
for m in "$@"; do one $m & while [ $(jobs -rp | wc -l) -ge 2 ]; do sleep 0.3; done; done; wait
cat $OUT/*.log > $OUT/all; echo "== s3lint"; for m in "$@"; do grep -oE 'warning: \[204..\]' $OUT/$m.log | sort | uniq -c | sed "s/^/$m /"; done
