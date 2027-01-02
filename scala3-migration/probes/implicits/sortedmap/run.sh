# run.sh: which of two implicits each compiler resolves, for the sorted map case and variants of it. ../../../SORTEDMAP.md explains the results.
# Takes the class paths from $S3_WORK, as ../run.sh does. Exits 0 if the table is that of expected.txt. About 20 seconds; --update rewrites it.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; export J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java L2=$(cat $S/corpus/libs-2.13.cp) L3=$(cat $S/corpus/libs-3.cp)
W=$(mktemp -d); export W; cd $H; mkdir $W/src; cp *.scala $W/src
v() { sed -E "$3" $1.scala > $W/src/"$1, $2.scala"; cmp -s $1.scala $W/src/"$1, $2.scala" && { echo "no change: $2"; exit 1; }; }
# One change to each
v Shape "general only" '/implicit def sorted/d'
v Shape "sorted only" '/implicit def general/d'
v Shape "general bounded by CMap" 's/<: IMap\[X, Y\]/<: CMap[X, Y]/'
v Shape "sorted bounded by ISorted" 's/<: CSorted\[X, Y\]/<: ISorted[X, Y]/'
v Shape "no MOps bound on general" 's/ with MOps\[X, Y, CC\]//'
v Shape "no SOps bound on sorted" 's/ with SOps\[X, Y, CC\]//'
v Shape "no Ord on sorted" 's/\(implicit o: Ord\[K\]\)//'
v Shape "Ord on both" '/implicit def general/s/V\]:/V](implicit o: Ord[K]):/'
v Shape "Ord on general instead" '/implicit def sorted/s/\(implicit o: Ord\[K\]\)//; /implicit def general/s/V\]:/V](implicit o: Ord[K]):/'
v Shape "That given" 's/\.go\)/.go[ISorted[Int, Int]])/'
v Shape "From invariant" 's/BF\[-From/BF[From/'
v Shape "general declared first" '/implicit def sorted/{h;d};/implicit def general/G'
v Shape "general in parent trait" '/implicit def general/d;/trait Low /a implicit def general[CC[X, Y] <: IMap[X, Y] with MOps[X, Y, CC], K0, V0, K, V]: BF[CC[K0, V0], (K, V), CC[K, V]] = bf("general")'
v Shape "given (3.9 only)" 's/implicit def (sorted|general)/given \1/; s/\(implicit o/(using o/; s/import Implicits\._/import Implicits.given/'
v Collections "general bounded by collection.Map" 's/<: Map\[X, Y\]/<: scala.collection.Map[X, Y]/'
v StdLib "key without an Ordering" 's/\(Int, Int\)\]\.go/(Key, Int)].go/'
one() { # one NAME COMPILER: what the program prints, or why it does not compile
  local n=$1 c=$2 L=$L2 D; D=$(mktemp -d $W/out.XXXX); local -a C=(scala.tools.nsc.Main -cp "$L2"); [ $c = 2.13 ] || { L=$L3; C=(dotty.tools.dotc.Main -color:never -source:$c -classpath "$L3"); }
  if $J -cp $L "${C[@]}" -nowarn -d $D "$W/src/$n.scala" > $D/log 2>&1; then r=$($J -cp $D:$L Main 2>&1 | head -1)
  elif grep -qi ambiguous $D/log; then r="error, ambiguous"; elif grep -qE 'could not find implicit|Cannot construct a collection' $D/log; then r="error, none found"; else r="error, other"; fi
  echo "$n | $c | $r"
}
export -f one
for f in $W/src/*.scala; do n=$(basename "$f" .scala); for c in 2.13 3.0-migration 3.9; do [[ $n == *"3.9 only"* && $c != 3.9 ]] || printf '%s\0%s\0' "$n" $c; done; done | xargs -0 -n2 -P6 bash -c 'one "$0" "$1"' | LC_ALL=C sort > $W/results
[ "$1" != --update ] || cp $W/results expected.txt
diff $W/results expected.txt && cat expected.txt && echo "as expected"
