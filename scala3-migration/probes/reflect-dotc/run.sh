# run.sh WORKDIR: the reflection shim on the real Scala 3 compiler instead of tasty-query, compared on answers, cost, threads and compiler versions.
# WORKDIR is printed by ../reflect-facade/run.sh, which builds the tasty-query shim, the model classes and the tests. The tests are not recompiled for the
# compiler shim: its public API is the same, so only the shim's class directory changes. RUNS sets the JVMs per cost figure (5), FOR the seconds of each stress run (30).
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; F=${1:?WORKDIR of reflect-facade/run.sh}; B=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; J="nice $B/java"; W=$(mktemp -d $S/dotc.XXXX)
O=$S/corpus/out213; A=$O/annotations; L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); M=~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2; T=$H/../../../optimus/platform/projects/reflect/src/test/scala
TQ=$(ls $M/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); JU=$(ls $M/junit/junit/4*/junit-4*[0-9].jar | tail -1):$(ls $M/org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3.jar)
D=$(for m in stubs alarms annotations scala_compat collections spray_json stagingplugin core_macro reflect inputs utils breadcrumbs core_config debugger gsf_breadcrumbs instrumentation core entityagent; do printf "$O/$m:"; done)
R=$(tr : '\n' <<< $L2 | grep -E '/scala-(reflect|compiler)-' | paste -sd: -) # core refers to scala.reflect.api
three() { $J -Xss8m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn "$@"; }
differ() { diff $1 $2 | grep -c '^<'; }
mkdir $W/{shim,t3,cost2,cost3,race,iso}; echo "work dir $W"
three -classpath $L3 -d $W/shim $H/src/*.scala || exit 1
q=$F/f3:$TQ; d=$W/shim

echo "== the shim's own tests on the compiler"
three -classpath $W/shim:$JU:$L3 -d $W/t3 $T/optimus/reflect/*.scala && $J -cp $W/t3:$d:$JU:$L3 org.junit.runner.JUnitCore optimus.reflect.CurrentMirrorTest optimus.reflect.InheritedTypeTagTest | grep -E '^OK|^Tests|^[0-9]+\)'

echo "== answers that differ from scala-reflect's"
$J -cp $F/s3:$F/m3:$F/3:$d:$A:$L3 optimus.t.Dump > $W/3.txt 2> $W/3.err; $J -cp $F/s3:$F/m2:$F/3:$d:$A:$L3 optimus.t.Dump > $W/32.txt 2> $W/32.err; $J -cp $F/s3:$F/m3:$F/3:$d:$A:$L3 optimus.t.Ops > $W/ops3.txt 2> $W/ops3.err
$J -Xmx3g -Xss8m -cp $F/s2:$D$F/2:$L2 optimus.t.Scale $O/core 1 > $W/c2.txt 2> $W/c2.err
for b in q d; do mkdir $W/core.$b; cp $W/c2.txt $W/core.$b/c2.txt; $J -Xmx3g -Xss8m -cp $F/s3:$D$F/3:${!b}:$L3:$R optimus.t.Scale $O/core 1 > $W/core.$b/c3.txt 2> $W/core.$b/err; done
row() { printf '%-42s %7s %12s %9s\n' "$@"; }; row '' answers tasty-query compiler
row 'DAL schema, classes built by Scala 3' $(wc -l < $F/2.txt) $(differ $F/2.txt $F/3.txt) $(differ $F/2.txt $W/3.txt); row 'DAL schema, classes built by 2.13' $(wc -l < $F/2.txt) $(differ $F/2.txt $F/32.txt) $(differ $F/2.txt $W/32.txt)
row 'other operations' $(wc -l < $F/ops2.txt) $(differ $F/ops2.txt $F/ops3.txt) $(differ $F/ops2.txt $W/ops3.txt); row "core's 2.13 classes" $(grep -c ' => ' $W/c2.txt) $(differ $W/c2.txt $W/core.q/c3.txt) $(differ $W/c2.txt $W/core.d/c3.txt)
for b in q d; do [ $b = q ] && echo "-- core, tasty-query" || echo "-- core, compiler"; python3 $H/../reflect-facade/classify.py $W/core.$b; done
python3 - $W $O/core $B/javap <<'PY'
import collections, re, subprocess, sys
W, core, javap = sys.argv[1:]; load = lambda f: dict(l.rstrip('\n').split(' => ', 1) for l in open(f) if ' => ' in l)
a, b = load(W + '/c2.txt'), load(W + '/core.d/c3.txt'); gone = collections.defaultdict(list)
for c in a:
    if a[c] != b[c] and 'FAILS' not in a[c] + b[c]:
        x, y = (collections.Counter(s.split('> ', 1)[1].split('; ')) for s in (a[c], b[c]))
        for k in x - y: gone[c].append(re.sub(':.*', '', k.split(' ', 1)[1]).strip())
hidden = 0; classes = set()
for c, names in gone.items():
    out = subprocess.run([javap, '-p', '-cp', core, c], capture_output=True, text=True).stdout
    if 'Compiled from "' in out and '.java"' in out:
        n = sum(bool(re.search(r'private .*\b' + re.escape(m) + r'(\(|;)', out)) for m in names); hidden += n; classes |= {c} if n else set()
print(f'-- of the members the compiler shim lacks, {hidden} are private members of {len(classes)} Java classes: the compiler does not read those')
PY

echo "== cost: fresh JVMs in turn, -Xmx3g, serial GC, 400 classes of core and every member of each"
C3=$S/core3/out:$(ls -d $S/core3/deps/* | grep -v /shim | paste -sd: -):$O/stubs:$O/inputs:$O/entityagent
three -source:3.0-migration -classpath $q:$L3 -d $W/cost3 $H/test/Cost.scala && $J -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -usejavacp -cp $F/2:$L2 -d $W/cost2 $H/test/Cost.scala || exit 1
cost() { $J -Xmx3g -Xss8m -XX:+UseSerialGC -cp "$2" optimus.t.Cost $3 400 | grep -E '^[0-9 -]+$' | sed "s/^/$1 /"; }
for i in $(seq ${RUNS:-5}); do
  cost "2.13-classes scala-reflect" $W/cost2:$D$F/2:$L2 $O/core
  cost "2.13-classes tasty-query" $W/cost3:$D$q:$L3:$R $O/core; cost "2.13-classes compiler" $W/cost3:$D$d:$L3:$R $O/core
  cost "3-classes tasty-query" $W/cost3:$C3:$q:$L3 $S/core3/out; cost "3-classes compiler" $W/cost3:$C3:$d:$L3 $S/core3/out
done > $W/cost.txt; python3 - $W/cost.txt <<'PY'
import collections, statistics, sys
d = collections.defaultdict(list)
for l in open(sys.argv[1]): p = l.split(); d[p[0], p[1]].append([int(x) for x in p[2:]])
print(f"{'median (range)':28}{'first answer ms':>19}{'400 classes ms':>19}{'again ms':>10}{'heap MB':>9}{'metaspace MB':>14}{'JVM classes':>13}{'failed':>8}{'runs':>6}")
for k, v in d.items():
    c = list(zip(*v)); m = [statistics.median(x) for x in c]; r = lambda i: f'{m[i]:.0f} ({min(c[i])}-{max(c[i])})'
    print(f"{' '.join(k):28}{r(0):>19}{r(1):>19}{m[2]:>10.0f}{m[3] / 1024:>9.0f}{m[4] / 1024:>14.0f}{m[5]:>13.0f}{m[7]:>8.0f}{len(v):>6}")
PY
jars() { tr : '\n' <<< $L3 | grep -E "/($1)-"; }
echo "jars, tasty-query: $(stat -L -c %s $TQ $(jars tasty-core_3) | paste -sd+ | bc) bytes; compiler: $(stat -L -c %s $(jars 'scala3-compiler_3|scala3-interfaces|tasty-core_3|scala-asm|compiler-interface|util-interface') | paste -sd+ | bc) bytes"

echo "== threads"
three -classpath $q:$L3 -d $W/race $H/../reflect-facade/stress/ShimRace.scala $H/test/Kept.scala || exit 1
for b in q d; do [ $b = q ] && echo "-- tasty-query" || echo "-- compiler"; for t in Kept "ShimRace"; do $J -Xmx6g -Xss8m -cp $W/race:${!b}:$D$L3:$R optimus.t.$t $O/utils 8 ${FOR:-30}; done; done
echo "-- compiler without the lock"; $J -Doptimus.reflect.dotc.unlocked=true -Xmx6g -Xss8m -cp $W/race:$d:$D$L3:$R optimus.t.ShimRace $O/utils 8 15 2>&1 | grep -E '^(deadlock|[0-9]+ )|Exception' | cut -c1-200 | sort | uniq -c | sort -rn | head -5

echo "== the compiler in a class loader below the application's"
OWN=$(jars 'scala3-compiler_3|scala3-interfaces|tasty-core_3|scala-asm|compiler-interface|util-interface' | paste -sd:); $B/javac -d $W/iso $H/test/Isolated.java; $J -cp $W/iso:$F/m3:$F/3:$A:$(jars 'scala-library|scala3-library_3' | paste -sd:) Isolated $d:$OWN

echo "== compiler versions"
uses() { $B/javap -c -p -cp $1 $(cd $1 && find . -name '*.class' | sed 's|^\./||; s|\.class$||; s|/|.|g') 2>/dev/null | grep -oE "(Method|Field) $2[^ ]*" | sort -u; }
uses $d dotty/tools/ > $W/uses.d; uses $F/f3 tastyquery/ > $W/uses.q; for b in d q; do echo "$b: $(wc -l < $W/uses.$b) distinct methods and fields, of $(sed -E 's/^[A-Za-z]+ ([^.:]*)[.:].*/\1/' $W/uses.$b | sort -u | wc -l) classes"; done
REST=$(tr : '\n' <<< $L3 | grep -vE '/(scala-library|scala3-library_3|scala3-interfaces|tasty-core_3|scala3-compiler_3)-' | paste -sd:)
for v in 3.8.0 3.10.0 3.10.2-RC3; do V=$(ls $M/org/scala-lang/{scala-library,scala3-library_3,scala3-interfaces,tasty-core_3,scala3-compiler_3}/$v/*.jar | paste -sd:); mkdir $W/v$v
  $J -Xss8m -cp $V:$REST dotty.tools.dotc.Main -color:never -nowarn -classpath $V:$REST -d $W/v$v $H/src/*.scala > $W/v$v.log 2>&1
  $J -cp $F/s3:$F/m2:$F/3:$d:$A:$V:$REST optimus.t.Dump > $W/on$v.txt 2> $W/on$v.err; echo "$v: $(grep -cE '^-- .*Error' $W/v$v.log) source errors; shim built by 3.9.0 gives $(differ $F/2.txt $W/on$v.txt) differences on 2.13 classes $(grep -m1 -oE '[A-Za-z]+Error.*' $W/on$v.err | cut -c1-160)"; done
