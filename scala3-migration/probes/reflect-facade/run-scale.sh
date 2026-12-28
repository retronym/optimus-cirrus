# run-scale.sh WORKDIR: read every class of core (built by 2.13) with scala-reflect and with the facade, and compare.
# WORKDIR is printed by run.sh. Core's classes go before common/Stubs.scala's, which reuse some of their names. Also times one and eight threads.
W=$1; S=${S3_WORK:?}; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java; O=$S/corpus/out213; L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp)
D=$(for m in stubs alarms annotations scala_compat collections spray_json stagingplugin core_macro reflect inputs utils breadcrumbs core_config debugger gsf_breadcrumbs instrumentation core entityagent; do printf "$O/$m:"; done)
TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar)
# Core refers to scala.reflect.api, which the Scala 3 class path lacks.
R=$(tr ':' '\n' <<< $L2 | grep -E '/scala-(reflect|compiler)-' | paste -sd: -)
F=$W/s3:$D$W/3:$W/f3:$TQ:$L3:$R
echo "== scala-reflect"; $J -Xmx3g -Xss8m -cp $W/s2:$D$W/2:$L2 optimus.t.Scale $O/core 1 2>&1 > $W/c2.txt | tail -1
echo "== facade"; $J -Xmx3g -Xss8m -cp $F optimus.t.Scale $O/core 1 2>&1 > $W/c3.txt | tail -1
for i in 1 2 3; do $J -Xmx3g -Xss8m -cp $F optimus.t.Scale $O/core 8 2>&1 > $W/c8.$i.txt | tail -1; echo "   $(diff $W/c3.txt $W/c8.$i.txt | grep -c '^<') answers changed with 8 threads"; done
echo "== of $(grep -c ' => ' $W/c2.txt) classes ($(grep -c ^SKIPPED $W/c2.txt) more do not load), $(diff $W/c2.txt $W/c3.txt | grep -c '^<') differ"
python3 $(dirname $0)/classify.py $W
for v in 2 3; do [ $v = 2 ] && P=$W/s2:$D$W/2:$L2 || P=$F; $J -Xmx3g -Xss8m -cp $P optimus.t.Scale $O/core 1 flags 2>/dev/null | grep ^FLAGS | sort > $W/flags$v.txt & done; wait
python3 - $W <<'PY'
import collections, sys
def load(v):   # overloads share a name, so they are compared as a group
    d = collections.defaultdict(list)
    for l in open(f'{sys.argv[1]}/flags{v}.txt'): k, _, f = l.strip().partition(' : '); d[k].append(f)
    return d
a, b = load(2), load(3); both = [k for k in a if k in b and len(a[k]) == len(b[k])]; diff = collections.defaultdict(list)
for k in both:
    for x, y in zip(sorted(a[k]), sorted(b[k])):
        for p, q in zip(x.split(), y.split()):
            if p != q: diff[f'{p} -> {q}'].append(k)
print(f'== flags of {len(both)} classes and members, of {len(a)}: {len({k for v in diff.values() for k in v})} differ')
for d, ks in sorted(diff.items(), key=lambda x: -len(x[1])): print(f'   {len(ks):5} {d:40} {ks[0][6:]}; {ks[len(ks)//2][6:]}')
PY
