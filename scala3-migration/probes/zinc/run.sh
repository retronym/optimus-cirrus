# run.sh [scala version ...]: edits small projects under Zinc 1.13.1, and compares each incremental build with a clean one.
#   UNDER  the incremental build gives another result     stale  other bytecode, same result
#   over   it recompiled more than the edit needs         ok     neither
# 2.13.18 runs the Scala 2 counterparts. ZINC_TESTS=<zinc checkout> adds the Scala 3 scripted tests that are marked pending at ZINC_REF.
# FILTER=<regex> picks cases, SPLIT=1 restarts the JVM before the edit, PIPELINED=1 compiles against early TASTy, NAMES=1 shows changed names.
set -o pipefail; H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}/zinc; mkdir -p $S/empty $S/h; echo "object E" > $S/empty/E.scala; cd $H
export JAVA_HOME=${JAVA21_HOME:-~/.sdkman/candidates/java/21.0.12+1.1-tem}; export PATH=$JAVA_HOME/bin:$PATH
jars(){ local out=$S/cp-$1; shift; [ -s $out ] || scala-cli compile --server=false "$@" --print-class-path $S/empty 2>/dev/null | tail -1 | tr ':' '\n' | grep '\.jar$' > $out; }
jars zinc -S 2.13.18 --dependency org.scala-lang:scala-compiler:2.13.18 --dependency org.scala-sbt:zinc_2.13:1.13.1
Z=$(paste -sd: $S/cp-zinc); java -cp $Z scala.tools.nsc.Main -nowarn -usejavacp -d $S/h src/*.scala || exit 1
if [ -n "$ZINC_TESTS" ]; then
  R=${ZINC_REF:-claude/scala3-ctor-purity-pending}; T=$S/scripted; mkdir -p $T
  git -C $ZINC_TESTS archive $R $(for t in $(git -C $ZINC_TESTS ls-tree -r --name-only $R zinc/src/sbt-test | grep '/pending$'); do d=$(dirname $t); git -C $ZINC_TESTS show $R:$d/build.json 2>/dev/null | grep -qE '"3' && echo $d; done) | tar x -C $T
fi
for V in ${@:-3.10.1}; do
  echo "== $V${SPLIT:+, JVM restarted before the edit}${PIPELINED:+, pipelined}"; O=$(mktemp -d $S/run-$V-XXXX); P=
  case $V in
    2.*) jars $V -S $V --dependency org.scala-lang:scala-compiler:$V --dependency org.scala-lang:scala2-sbt-bridge:$V; P="-Dprobe.cp=$(grep scala-reflect $S/cp-$V)" ;;
    *) jars $V -S $V --dependency org.scala-lang:scala3-compiler_3:$V --dependency org.scala-lang:scala3-sbt-bridge:$V
       CP=$(paste -sd: $S/cp-$V); mkdir -p $O/{plug,lib}; D(){ java -cp "$CP" dotty.tools.dotc.Main -nowarn "$@"; }; cp ../plugin/res/plugin.properties $O/plug/
       D -classpath "$CP" -d $O/plug ../plugin/src/{LateInfo,KeyMembers,StoredFields,NestedEntities,EntityProbe,OptimusEntities,DelayedInitBodies,AutoAsync}.scala && javac -d $O/lib ../plugin/user/{loom,nodeA}.java && D -classpath "$CP:$O/lib" -d $O/lib ../plugin/user/Lib.scala || exit 1
       P="-Dprobe.plugin=$O/plug -Dprobe.cp=$O/lib" ;;
  esac
  for M in ${SPLIT:+first second} $([ -z "$SPLIT" ] && echo all); do
    java $P ${ZINC_TESTS:+-Dprobe.scripted=$S/scripted} ${PIPELINED:+-Dprobe.pipelining=1} ${NAMES:+-Dprobe.names=1} -cp $S/h:$Z zincprobe.Harness $O/w $V $S/cp-$V $M "$FILTER" | sed "s#$O/w/[^/]*/##g" | cut -c1-${WIDTH:-300}
  done
done
