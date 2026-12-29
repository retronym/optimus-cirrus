# run.sh: runs the golden-name tests of core, platform and priql against the 2.13 production code, checks that they
# fail when types are renamed, then compares the names from the Scala 3 TypeInfo prototype with core's.
# UPDATE=1 rewrites the golden files instead of comparing.
# Needs probes/corpus built through core, entityagent and entityplugin in $S3_WORK, and priql ($PRIQL_OUT).
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}; ROOT=$(git -C $H rev-parse --show-toplevel)
R=$ROOT/optimus/platform/projects; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; O=$S/corpus/out213
Q=${PRIQL_OUT:-$S/above/out213/priql}; W=$(mktemp -d $S/names.XXXX); echo "work dir $W"
L2=$(cat $S/corpus/libs-2.13.cp); D=
for m in stubs alarms annotations scala_compat collections spray_json stagingplugin core_macro reflect inputs utils breadcrumbs core_config debugger gsf_breadcrumbs instrumentation core entityagent; do D=$D$O/$m:; done
D=$D$L2; for jar in junit/junit/4.13.2/junit-4.13.2 org/hamcrest/hamcrest-core/1.3/hamcrest-core-1.3; do
  f=~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/$jar.jar; [ -f $f ] || { echo "missing $f"; exit 1; }; D=$f:$D; done
[ -d $Q ] || { echo "priql is not built at $Q: set PRIQL_OUT"; exit 1; }
sc() { # sc <out> <classpath prefix> <sources...>
  local out=$1 cp=$2; shift 2; mkdir -p $out
  $J/java -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ -Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq \
    -Xplugin:$O/entityplugin:$O/stagingplugin:$O/alarms:$O/scala_compat:$O/annotations:$O/spray_json:$L2 \
    -P:entity:enableStaging:true -P:entity:silence:20515 -cp $cp$D -d $out "$@" > $out.log 2>&1 || { cat $out.log; echo "FAILED to compile $(basename $out)"; return 1; }; }
ju() { # ju <log> <classpath prefix> <class>
  $J/java -Xss4m -XX:+UseSerialGC -javaagent:$W/agent.jar --add-exports java.base/jdk.internal.vm=ALL-UNNAMED \
    --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-opens java.base/java.lang=ALL-UNNAMED \
    -Doptimus.graph.async.profiler=false $UP -cp $2$D org.junit.runner.JUnitCore $3 > $1 2>&1; }

printf 'Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n' > $W/m.mf
$J/jar cfm $W/agent.jar $W/m.mf -C $O/entityagent .

# The parts of platform, versioning_runtime, dal_core and dal_client that produce names, compiled from the repo.
mkdir -p $W/stored $W/uuid
sed 's|^}|  public boolean isTrueBase64() { return false; }\n}|' $(find $H/../corpus/stubs -name MSUuid.java) > $W/uuid/MSUuid.java
$J/javac -d $W/stored $W/uuid/MSUuid.java
P=$R/dal_client/src/main; p=$P/scala/optimus; v=$R/platform/src/main/scala/optimus/platform/versioning
STORED="$v/VersioningUtilsBase.scala $R/platform/src/main/scala-2.13/optimus/platform/versioning/VersioningUniverse.scala $v/RegisteredFieldType.scala $v/RegisteredFieldTypeOf.scala $v/TypeInfoApiBase.scala $v/runtime/TypeInfoRuntime.scala
  $R/versioning_runtime/src/main/scala/optimus/platform/versioning/Shape.scala $p/platform/MSUnique.scala
  $p/breadcrumbs/pickling/ChainedIDPickling.scala $R/dal_core/src/main/scala/optimus/platform/dal/session/RolesetMode.scala"
for f in EmbeddablePicklers PIIElementUnpickler Compression {Default,Tuple,DateTime}{Picklers,Unpicklers} Default{Pickler,Unpickler,Ordering}Factory UnexpectedUnpickleObjectException UnexpectedPickledTypeException UnpickleException; do
  STORED="$STORED $p/platform/pickling/$f.scala"; done
mkdir -p $W/stored/META-INF/services; cp $P/resources/META-INF/services/*pickling* $W/stored/META-INF/services/

suite() { # suite <dir> <projects root>: compile and run the three tests
  local d=$1 r=$2 fail=0; mkdir -p $d
  sc $d/core "" $(find $r/core/src/test/scala -name '*.scala' ! -name TweakHandlerTypesTest.scala) || return 1
  sc $d/platform $d/core:$W/stored: $(find $r/platform/src/test/scala/optimus/platform/names -name '*.scala') & a=$!
  sc $d/priql $d/core:$Q: $(find $r/priql/src/test/scala/optimus/platform/names -name '*.scala') & b=$!
  wait $a || fail=1; wait $b || fail=1; [ $fail = 0 ] || return 1
  G=/optimus/platform/names
  UP=${UPDATE:+-Doptimus.names.update=$R/core/src/test/resources$G}; ju $d/core.out $d/core:$R/core/src/test/resources: optimus.platform.names.CoreNamesTest & a=$!
  UP=${UPDATE:+-Doptimus.names.update=$R/platform/src/test/resources$G}; ju $d/platform.out $d/platform:$d/core:$R/platform/src/test/resources:$W/stored: optimus.platform.names.StoredNamesTest & b=$!
  UP=${UPDATE:+-Doptimus.names.update=$R/priql/src/test/resources$G}; ju $d/priql.out $d/priql:$d/core:$R/priql/src/test/resources:$Q: optimus.platform.names.QueryNamesTest & c=$!
  wait $a; wait $b; wait $c
  for m in core platform priql; do echo "$m: $(grep -E '^OK|^Tests run' $d/$m.out || echo 'DID NOT RUN')"; grep -E '^[0-9]+\) |ComparisonFailure' $d/$m.out | cut -c1-220; done; }

# Scala 3: the same corpus without the annotations that need the entity plugin, and without the stored-field carrier.
scala3() {
  mkdir -p $W/s3src $W/s3; local C3=$(cat $S/corpus/libs-3.cp) t=$R/core/src/test/scala/optimus/platform/names
  sed -E 's/@(stored|entity|embeddable|node)(\([^)]*\))? ?//g; /^import /d; /Every kind of type that a stored field/,$d' $t/Corpus.scala > $W/s3src/Corpus.scala; echo '}' >> $W/s3src/Corpus.scala
  # The prototype's macro crashes the compiler on Box[_], so that name shows up as missing.
  sed '/"wildcard"/d' $t/CorpusTypeInfos.scala > $W/s3src/CorpusTypeInfos.scala
  $J/java -Xss8m -cp $C3 dotty.tools.dotc.Main -color:never -nowarn -usejavacp -d $W/s3 $H/scala3/{TypeInfo,Summon}.scala > $W/s3.log 2>&1 &&
  $J/java -Xss8m -cp $W/s3:$C3 dotty.tools.dotc.Main -color:never -nowarn -usejavacp -source:3.0-migration -language:implicitConversions -d $W/s3 $W/s3src/*.scala $H/scala3/Main.scala >> $W/s3.log 2>&1 || { cat $W/s3.log; return 1; }
  $J/java -cp $W/s3:$C3 optimus.platform.names.Main > $W/s3.out; }

scala3 & s3=$!
sc $W/stored $W/stored: $H/stubs/Dal.scala $STORED || exit 1
if [ -n "$UPDATE" ]; then suite $W/main $R; echo "golden files rewritten"; exit; fi
for m in core platform priql; do mkdir -p $W/renamed-src/$m/src; cp -R $R/$m/src/test $W/renamed-src/$m/src/; done
find $W/renamed-src -name '*.scala' | xargs sed -i 's/\bLeaf\b/Leef/g; s/\bPerson\b/Persona/g'
suite $W/main $R > $W/main.txt & a=$!; suite $W/renamed $W/renamed-src > $W/renamed.txt & b=$!; wait $a $b
echo "== against the golden files: all must pass"; cat $W/main.txt
echo "== with two types renamed: all three modules must fail"; cat $W/renamed.txt
echo "== Scala 3 TypeInfo prototype against core's typeinfo.txt"
wait $s3 && { g=$R/core/src/test/resources/optimus/platform/names/typeinfo.txt; echo "$(grep -Fxf $g $W/s3.out | wc -l) of $(wc -l < $g) names match"; diff $g $W/s3.out; }
