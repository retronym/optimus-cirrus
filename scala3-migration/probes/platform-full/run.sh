# run.sh: all of the dal, platform and profiler modules (common.py), compiled by 2.13 and by Scala 3 with -Ycheck:all, and then compared:
#   property infos   every one that either build creates, with its class and flags
#   links            references that would fail when run
#   layout/          the members of stored entities and events, which pickling finds by reflection
#   errors/          code that both reject
#   roundtrip/       entities and events written to and read from an in-memory DAL server
#   old classes      the round trip again, where all classes or only the traits have no class record
#   named types      values whose type the code names, and entities, stored and read without loading any reflection library
#   class records    what both plugins record on the stored classes of these modules, and what is read from it, compared with each other and with reflection
#   unit tests       SchemaFieldsTest, TypeDescTest and ClassDescTest of platform, run on both
# Needs probes/corpus in $REF_WORK or $S3_WORK, and probes/core3 and probes/priql3 (build.sh and b213.sh) in $S3_WORK. SKIP213=1 keeps the 2.13 build, SKIP3=1 the other. Exits 0 if the results match.
H=$(cd $(dirname $0) && pwd); export S3_WORK=${S3_WORK:?}; W=$S3_WORK/platform-full; mkdir -p $W/t; cd $W; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; fail=0
export J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2); export PYTHONDONTWRITEBYTECODE=1
[ -n "$SKIP213" ] || python3 $H/build213.py || exit 1
[ -n "$SKIP3" ] || python3 $H/build3.py -Ycheck:all -Xcheck-macros || exit 1
eval "$(cd $H && python3 - <<'P'
from common import *
import shlex
v=lambda k,x: print(k+'='+shlex.quote(x))
v('C2',W+'/out213/platform_profiler:'+cp213('platform_profiler')); v('C3',W+'/out3/platform_profiler:'+cp3('platform_profiler')); v('L2',L2); v('L3',L3); v('Q',Q); v('IMPORTS',IMPORTS); v('AGENT',O+'/entityagent')
v('P2',':'.join([O+'/'+m for m in 'entityplugin spray_json utils collections alarms scala_compat annotations stagingplugin core_macro'.split()]+[x for x in L2.split(':') if not re.search(r'scala-(library|reflect|compiler)',x)]))
v('M2',':'.join(W+'/out213/'+m for m in DEPS)); v('M3',':'.join(W+'/out3/'+m for m in DEPS))
P
)"
ASM=$(tr : '\n' <<< $L2 | grep asm | paste -sd:)
echo '== property infos'; $J/java -cp $ASM $H/../core3/InfoCheck.java $M2:$Q/out213 $M3:$Q/out > infos.txt; cut -c1-200 infos.txt
# Whether a type depends on a parameter isn't known before typer, so these two get the class that 2.13 uses for dependent types.
[ "$(grep -v '^differs .*pluginHackDataAccess get.*ItemDataInSurface: PropertyInfo4 si | GenPropertyInfo si$' infos.txt | wc -l)" = 1 ] || fail=1
echo '== links'; $J/java -cp $ASM $H/../core3/LinkCheck.java $C3 $(tr : ' ' <<< $M3) > links.txt; grep MEMBER links.txt && fail=1; tail -1 links.txt
two() { rm -rf t/$1.213; mkdir -p t/$1.213; $J/java -Xss16m -Xmx3g -cp $L2 scala.tools.nsc.Main -nowarn -language:_ -Ymacro-annotations $IMPORTS -Xplugin:$P2 -P:entity:enableStaging:true -P:entity:loom:true -cp $C2 -d t/$1.213 $H/$1/*.scala; }
three() { rm -rf t/$1.3; mkdir -p t/$1.3; $J/java -Xss16m -Xmx3g -cp $L3 dotty.tools.dotc.Main -color:never -nowarn $IMPORTS -Xplugin:$Q/plug -P:entityprobe:optimus -P:entityprobe:loom -source:3.0-migration -language:implicitConversions,higherKinds,existentials,postfixOps -Ycheck:all -classpath $C3 -d t/$1.3 $H/$1/*.scala | grep -v '^checking'; return ${PIPESTATUS[0]}; }
two layout & p1=$!; two roundtrip & p2=$!; three layout & p3=$!; three roundtrip & p4=$!; for p in $p1 $p2 $p3 $p4; do wait $p || exit 1; done
echo '== layout'
members() { $J/javap -p -cp t/layout.$1 kr.$2 | grep -v ' static \| \$info()\|^Comp' | sed 's/^ *//' | grep -v '\$impl();' | sort; }
for c in Deal Desk Ev Plain; do diff <(members 213 $c) <(members 3 $c) > t/$c.diff && echo "$c: the same $(members 3 $c | wc -l) members" || { fail=1; echo $c; cat t/$c.diff; }; done
echo '== errors'; rm -rf t/err; mkdir -p t/err   # the line of each error, for code that is wrong on both
for f in $H/errors/*.scala; do n=$(basename $f .scala); mkdir -p t/err/$n; cp $f t/err/$n/; done
for n in $(ls -d t/err/[A-Z]*); do n=$(basename $n); H=t two err/$n > t/err/$n.213.log 2>&1 & H=t three err/$n > t/err/$n.3.log 2>&1 & done; wait
sed -n 's/.*\/\([A-Za-z0-9]*.scala:[0-9]*\): error: Optimus.*/\1/p' t/err/*.213.log | sort > t/err/213.txt; sed -n 's/^-- .*Error: .*\/\([A-Za-z0-9]*.scala:[0-9]*\):.*/\1/p' t/err/*.3.log | sort > t/err/3.txt
diff t/err/213.txt t/err/3.txt && [ $(wc -l < t/err/3.txt) = $(grep -c '// error' $H/errors/*.scala | awk -F: '{n+=$2} END {print n}') ] && echo "the same $(wc -l < t/err/3.txt) errors" || fail=1
echo '== round trip'
printf 'Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > t/m.mf; $J/jar cfm t/agent.jar t/m.mf -C $AGENT .
OPENS="--add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED --add-opens java.base/java.util.concurrent=ALL-UNNAMED --add-opens java.management/sun.management=ALL-UNNAMED"
go() { timeout 90 $J/java -XX:+UseSerialGC -javaagent:t/agent.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false -cp t/roundtrip.$1:$H/roundtrip:$2 optimus.dalroundtrip.Main > t/$1.raw 2>&1; grep '^###' t/$1.raw > t/$1.txt; }
go 213 $C2 & go 3 $C3 & wait
grep -l 'LFATAL\|safeTransform error' t/*.raw && { echo 'the agent failed on a class'; fail=1; }
$J/java -cp $ASM $H/../core3/InfoCheck.java t/roundtrip.213 t/roundtrip.3 | tail -5
# A val inherited from a trait has a real field in Scala 3, so it shows up among the fields. 2.13 keeps it in a node.
# Reflection ends the name of a field with a space if it has a getter. 2.13's plugin replaces the getters of an event, so there the space is missing.
for v in 213 3; do sed -i '/schema of Booked/s/  / /g' t/$v.txt; done
diff t/213.txt <(sed 's/backup$impl:[A-Za-z$]*, //' t/3.txt) && [ $(wc -l < t/3.txt) = $(grep -c '' $H/roundtrip/expected.txt) ] && diff t/3.txt $H/roundtrip/expected.txt && echo "identical, $(wc -l < t/3.txt) results" || fail=1
echo '== old classes'
old() { rm -rf t/roundtrip.$3.$1; $J/java -cp $ASM $H/Strip.java t/roundtrip.$1 t/roundtrip.$3.$1 $3 > t/$3.$1.log; go $3.$1 $2; sed -i '/schema of Booked/s/  / /g' t/$3.$1.txt; diff t/$1.txt t/$3.$1.txt > t/$3.$1.diff && echo "$1, $3: the same, $(cat t/$3.$1.log)" || { echo "$1, $3: different"; head -5 t/$3.$1.diff | cut -c1-300; }; }
(old 213 $C2 all & old 3 $C3 all & old 213 $C2 traits & old 3 $C3 traits & wait) | tee t/old.txt; [ $(grep -c ': the same, [1-9]' t/old.txt) = 4 ] || fail=1
echo '== named types'
named() { (C2=$2; C3=$2; [ $1 = 213 ] && two named || three named) > t/named.$1.log 2>&1; timeout 60 $J/java -XX:+UseSerialGC -Xlog:class+load:file=t/named.$1.cls -javaagent:t/agent.jar $OPENS -Doptimus.graph.async.profiler=false -cp t/named.$1:$2 optimus.named.Main 2>&1 | grep '^###' > t/named.$1.txt; }
stored() { timeout 60 $J/java -XX:+UseSerialGC -Xlog:class+load:file=t/stored.$1.cls -javaagent:t/agent.jar $OPENS -Doptimus.loom.transformations=true -Doptimus.loom.compiler.level=1 -Doptimus.graph.async.profiler=false -cp t/named.$1:t/roundtrip.$1:$H/roundtrip:$2 optimus.named.Store 2>&1 | grep '^###' > t/stored.$1.txt; }
(named 213 $C2:t/roundtrip.213; stored 213 $C2) & (named 3 $C3:t/roundtrip.3; stored 3 $C3) & wait
[ $(wc -l < t/named.3.txt) = 5 ] && diff t/named.213.txt t/named.3.txt && ! grep -hE ' (scala\.reflect\.runtime\.JavaUniverse|optimus\.reflect\.universe|tastyquery)' t/named.*.cls && echo "identical, 5 results, no reflection" &&
[ $(wc -l < t/stored.3.txt) = 5 ] && diff t/stored.213.txt t/stored.3.txt && ! grep -hE ' (scala\.reflect\.runtime\.JavaUniverse|optimus\.reflect\.universe\$|tastyquery\.[^ ]*) ' t/stored.*.cls && echo "identical, 5 results with entities, no reflection" || { fail=1; grep -E '[Ee]rror' t/named.*.log | head -5; }
echo '== class records'
records() { (if [ $1 = 213 ]; then two records; else three records; fi) > t/records.$1.log 2>&1; timeout 60 $J/java -Xss8m -XX:+UseSerialGC -javaagent:t/agent.jar $OPENS -Doptimus.graph.async.profiler=false -cp t/records.$1:$2 optimus.records.Main $(tr : ' ' <<< $3) t/layout.$1 t/roundtrip.$1 >> t/records.$1.log 2>&1; grep '^###' t/records.$1.log > t/records.$1.txt; grep -E '^(CHECKED|DIFFERENT|FAILED|ASKED|WRONG|TIME)' t/records.$1.log; }
records 213 $C2:t/layout.213:t/roundtrip.213 $M2 > t/records.213.sum & records 3 $C3:t/layout.3:t/roundtrip.3 $M3 > t/records.3.sum & wait
cat t/records.213.sum t/records.3.sum; diff t/records.213.txt t/records.3.txt && [ -s t/records.3.txt ] && [ $(cat t/records.*.sum | grep -cE ': 0 (different, 0 failed|wrong)') = 4 ] && echo "identical, $(wc -l < t/records.3.txt) lines" || fail=1
echo '== unit tests'
JU=$(coursier fetch -p junit:junit:4.13.2); mkdir -p t/schema; PS=$H/../../../optimus/platform/projects; cp $PS/platform/src/test/scala/optimus/platform/{util/dalschema,pickling}/*.scala $PS/core/src/test/scala/optimus/platform/names/{Corpus,GoldenNames}.scala t/schema/
schema() { ( H=t; if [ $1 = 213 ]; then C2=$2:$JU; two schema; else C3=$2:$JU; three schema; fi ) > t/schema.$1.log 2>&1 && $J/java -XX:+UseSerialGC -javaagent:t/agent.jar $OPENS -Doptimus.graph.async.profiler=false -cp t/schema.$1:$PS/platform/src/test/resources:$2:$JU org.junit.runner.JUnitCore optimus.platform.util.dalschema.SchemaFieldsTest optimus.platform.pickling.TypeDescTest optimus.platform.pickling.ClassDescTest >> t/schema.$1.log 2>&1; }
schema 213 $C2 & schema 3 $C3 & wait
for v in 213 3; do grep '^OK' t/schema.$v.log || { fail=1; echo "$v:"; grep -E '[Ee]rror|^[0-9]+\) |^Tests run' t/schema.$v.log | cut -c1-200 | head -12; }; done
exit $fail
