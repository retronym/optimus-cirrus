# run-shim-race.sh [commit]: eight threads read the class files of `utils` through the shim, from an empty cache each round; fails if any answer differs from one thread's.
# With a commit, tests the shim as it was then. 9011e39c is the last without a lock. FOR sets the seconds, 40 by default.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; R=$(git -C $H rev-parse --show-toplevel); W=$(mktemp -d $S/shimrace.XXXX); J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java
O=$S/corpus/out213; L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); M=optimus/platform/projects/reflect/src/main/scala-3
TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); X=$(tr ':' '\n' <<< $L2 | grep -E '/scala-(reflect|compiler)-' | paste -sd: -)
D=$(for m in $(ls $O); do printf "$O/$m:"; done)
mkdir $W/{src,shim,test}; if [ -n "$1" ]; then git -C $R archive $1 $M | tar x -C $W/src; else mkdir -p $W/src/$M; cp -R $R/$M/. $W/src/$M; fi
three() { $J -Xss8m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -usejavacp "$@"; }
three -classpath $TQ:$L3 -d $W/shim $W/src/$M/optimus/reflect/*.scala && three -classpath $W/shim:$TQ:$L3 -d $W/test $H/stress/ShimRace.scala || exit 1
$J -Xmx6g -Xss8m -cp $W/test:$W/shim:$TQ:$D$L3:$X optimus.t.ShimRace $O/${MODULE:-utils} ${THREADS:-8} ${FOR:-40}
