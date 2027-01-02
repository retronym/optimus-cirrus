# run.sh: does output depend on the order or grouping of files in a compile? Each version compiles the same
# sources in several orders, in two batches, and twice in the same order, then compares class and TASTy files.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; W=$(mktemp -d $S/det.XXXX); J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java
SRC=${1:-$H/src}; V=${V:-"2.13 3"}; echo "work dir $W"
sc() { v=$1; o=$2; shift 2; mkdir -p $o; L=$(cat $S/corpus/libs-$v.cp); M=dotty.tools.dotc.Main; [ $v = 2.13 ] && M="scala.tools.nsc.Main -language:_"
  $J -Xss8m -cp $L $M -nowarn -usejavacp $EXTRA -cp "$o:$CP" -d $o "$@" > $o.log 2>&1 || { echo "FAIL $o"; grep -m3 -i error $o.log; }; }
F=($(find $SRC -name '*.scala' | sort))
for v in $V; do
  ( sc $v $W/$v-sorted "${F[@]}" & sc $v $W/$v-again "${F[@]}" & sc $v $W/$v-reversed $(printf '%s\n' "${F[@]}" | tac) & wait
    for s in 1 2 3; do sc $v $W/$v-shuffle$s $(printf '%s\n' "${F[@]}" | shuf --random-source=<(yes $s)) & done; wait
    # incremental: recompile each file alone against the full output, and collect what it writes
    mkdir -p $W/$v-alone; export v W S J EXTRA CP; export -f sc; printf '%s\n' "${F[@]}" | xargs -P 4 -I{} bash -c 'CP="$W/$v-sorted:$CP"; sc $v $W/$v-one/$(echo {} | md5sum | cut -c1-8) {}'
    for d in $W/$v-one/*/; do cp -R $d. $W/$v-alone/; done ) &
done; wait
for v in $V; do for o in again reversed shuffle1 shuffle2 shuffle3 alone; do
  d=$(cd $W && diff -rq $v-sorted $v-$o | sed "s|$v-sorted|a|g"); echo "$v $o: $(grep -c '\.class' <<<"$d") class, $(grep -c '\.tasty' <<<"$d") tasty files differ of $(find $W/$v-sorted -name '*.class' | wc -l)"; sed -n 's/^Files a.\(.*\) and.*/    \1/p; s/^Only in \(.*\)/    only in \1/p' <<<"$d" | head -${N:-8}
done; done
