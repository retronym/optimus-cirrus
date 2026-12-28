# run.sh: the files that list a module's entities, after a full compile and three incremental ones, from the entity plugin on 2.13 and the probe plugin on Scala 3.
# Each step deletes the classes of the sources that changed, as Zinc does, and compiles only those. The files must be equal on both compilers, and equal to a clean build.
# Needs core built by both compilers, as in ../objects/run.sh. Exits 0 if all is equal. About 40 seconds.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; O=${REF_WORK:-$S}/corpus/out213; W=$(mktemp -d $S/metadata.XXXX); C=$S/core3; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; mkdir -p $W/{plug,types}; echo "work dir $W"
L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); D=; for m in $(ls $O); do D=$O/$m:$D; done; D2=$D$L2; D3=$C/out:$(ls -d $C/deps/* | paste -sd:):$O/stubs:$O/inputs:$O/entityagent:$L3
P=$O/entityplugin:$O/spray_json:$O/utils:$O/collections:$O/alarms:$O/scala_compat:$O/annotations:$O/stagingplugin:$O/core_macro:$(tr : "\n" <<< $L2 | grep -vE "scala-(library|reflect|compiler)" | paste -sd:)
Y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq
dotc() { $J/java -Xss16m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -language:implicitConversions "$@"; }
dotc $Y -classpath $D3 -d $W/types $H/../simplecalcs/scala3/PropertyInfoTypes.scala &
dotc -classpath $L3 -d $W/plug $H/../plugin/src/{LateInfo,KeyMembers,StoredFields,NestedEntities,EntityProbe,OptimusEntities,DelayedInitBodies,AutoAsync}.scala && cp $H/../plugin/res/plugin.properties $W/plug/ & wait
printf 'package md\nimport optimus.platform._\n@stored @entity trait Animal { val name: String }\n@embeddable trait Shape\n' > $W/base.scala
b1='@stored @entity class Dog(val name: String) extends Animal\n@entity class Shed(val n: Int)\n@embeddable final case class Square(a: Int) extends Shape\n@entity object Tools\nclass Yard(val n: Int) { @entity class Hut(val m: Int) }\n'
b2='@stored @entity class Cat(val name: String) extends Animal\n@entity class Shed(val n: Int)\nclass Square(val a: Int)\n@embeddable case object Dot extends Shape\n'
b3='class Shed(val n: Int)\n'
c2() { $J/java -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ $Y -Xplugin:$P -P:entity:enableStaging:true -P:entity:loom:true -cp $1:$D2 -d "$@"; }
c3() { dotc $Y -Xplugin:$W/plug -P:entityprobe:optimus -P:entityprobe:loom -classpath $1:$W/types:$D3 -d "$@"; }
side() { local d=$W/$1; mkdir -p $d/inc $d/s0; $1 $d/inc $W/base.scala > $d/log 2>&1 || head -20 $d/log; cp $d/inc/*.json $d/s0
  for i in 1 2 3; do b=b$i; mkdir -p $d/clean$i $d/s$i; { echo 'package md'; echo 'import optimus.platform._'; printf "${!b}"; } > $d/Pets$i.scala
    find $d/inc/md -name '*.class' -o -name '*.tasty' | grep -vE '/(Animal|Shape)[$.]' | xargs rm -f
    $1 $d/inc $d/Pets$i.scala >> $d/log 2>&1 || tail -20 $d/log; cp $d/inc/*.json $d/s$i; $1 $d/clean$i $W/base.scala $d/Pets$i.scala >> $d/log 2>&1 || tail -20 $d/log; done; }
side c2 & side c3 & wait
cat > $W/norm.py <<'PY'
import json, sys, pathlib
w = pathlib.Path(sys.argv[1]); bad = 0
def read(d):
    r = {}
    for k in ('entity', 'stored', 'embeddable', 'event'):
        f = d / (k + '.json')
        for e in (json.loads(f.read_text()) if f.exists() else []): r[k, e['fullClassName']] = e
    return r
for i in range(4):
    a, c = read(w / f'c2/s{i}'), read(w / f'c3/s{i}')
    same = a == c
    clean = i == 0 or all(read(w / f'{s}/s{i}') == read(w / f'{s}/clean{i}') for s in ('c2', 'c3'))
    print(f'step {i}: {len(a)} entries on 2.13, {len(c)} on Scala 3,', 'equal' if same else 'different', '' if clean else ', not equal to a clean build')
    if not same or not clean or not a: bad = 1
    for k in sorted(set(a) | set(c)):
        if a.get(k) != c.get(k): print(' ', k, a.get(k), '|', c.get(k))
sys.exit(bad)
PY
python3 $W/norm.py $W && echo "all steps are equal"
