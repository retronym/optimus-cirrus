# deps.sh: compile every module below core with Scala 3, through all phases and in dependency order, each against the ones before it.
# Needs probes/corpus built by 2.13 in $S3_WORK or $REF_WORK, for the source lists and the Java-only modules. Output goes to $S3_WORK/core3/deps/MODULE.
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?}; C=${REF_WORK:-$S}/corpus; W=$S/core3; X=$W/depsrc; O=$W/deps; L=$W/deplog
J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp)
TQ=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar); SHIM=${SHIM_SRC:-$(dirname $H)/reflect-facade/scala-3}
MODULES="alarms annotations stagingplugin scala_compat collections spray_json core_macro utils breadcrumbs core_config debugger gsf_breadcrumbs instrumentation"
mkdir -p $X $O $L; find $X -type f -delete
JAVA=$C/out213/stubs:$C/out213/inputs:$C/out213/entityagent   # these three have no Scala
three() { $J/java -Xss16m -Xmx2g -cp $L3 dotty.tools.dotc.Main -color:never -source:3.0-migration -language:implicitConversions,higherKinds,existentials,postfixOps,reflectiveCalls "$@"; }
stamp() { cat "$@" | shasum | cut -c1-40; }   # a module is rebuilt when its sources, its dependencies or this script change
mkdir -p $O/shim; k=$(stamp $SHIM/*.scala); [ "$k" = "$(cat $L/shim.ok 2>/dev/null)" ] || { find $O/shim -type f -delete; $J/java -Xss8m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -classpath $TQ:$L3 -d $O/shim $SHIM/*.scala && echo $k > $L/shim.ok || exit 1; }
for m in $MODULES; do
  grep -vEf <(sed -n "s/^$m //p" $H/replaced-deps.txt; echo '^$') $C/$m.srcs | while read f; do
    d=$X/$m/$(sed -E 's|.*/src/main/||; s|.*/gen-|scala/optimus/breadcrumbs/crumbs/|; s|.*/override/|override/|' <<< $f); mkdir -p $(dirname $d); cp $f $d; done
  [ -d $H/scala-3-deps/$m ] && cp $H/scala-3-deps/$m/*.scala $X/$m/
done
mkdir -p $X/core_macro; cp $(dirname $H)/corpus/port3/*.scala $X/core_macro/
python3 $H/split.py deps $X || exit 1
grep -rlE 'scala\.reflect\.runtime' $X | xargs -r sed -i 's/scala\.reflect\.runtime/optimus.reflect/g'
module() { # module NAME DEPS: Scala first, then Java against it
  local m=$1 cp= d y= k; shift; for d in "$@"; do cp=$O/$d:$cp; done; cp=$cp$JAVA:$O/shim:$TQ:$L3; mkdir -p $O/$m
  case $m in alarms|annotations|scala_compat|spray_json|core_macro|stagingplugin) ;; *) y=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq;; esac
  find $X/$m -name '*.scala' -o -name '*.java' | sort > $L/$m.srcs
  k=$(stamp $(cat $L/$m.srcs) $L/shim.ok $(for d in "$@"; do echo $L/$d.ok; done) $H/deps.sh); [ "$k" = "$(cat $L/$m.ok 2>/dev/null)" ] && { echo "$m unchanged"; return 0; }
  rm -f $L/$m.ok; find $O/$m -type f -delete; : > $L/$m.log
  if grep -q '\.scala$' $L/$m.srcs; then three $y -classpath $cp -d $O/$m @$L/$m.srcs > $L/$m.log 2>&1 || { echo "$m FAIL $(grep -cE '^-- .*Error: ' $L/$m.log) errors $(grep -m1 -E 'Exception in thread|exception occurred' $L/$m.log)"; return 1; }; fi
  if grep '\.java$' $L/$m.srcs > $L/$m.jsrcs; then $J/javac -nowarn -proc:none -XDignore.symbol.file --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED -cp $O/$m:$cp -d $O/$m @$L/$m.jsrcs >> $L/$m.log 2>&1 || { echo "$m javac FAIL"; return 1; }; fi
  echo "$m ok: $(grep -c '\.scala$' $L/$m.srcs) Scala, $(wc -l < $L/$m.jsrcs) Java"; echo $k > $L/$m.ok; }
all() { local p r=0; for p in $(jobs -p); do wait $p || r=1; done; return $r; }   # modules on one line don't depend on each other
module alarms & module annotations & all || exit 1
A="alarms annotations"; module scala_compat $A & module spray_json $A & module core_macro $A & all || exit 1
A="$A scala_compat spray_json core_macro"; module collections $A & module stagingplugin $A & all || exit 1
A="$A collections stagingplugin"; module utils $A || exit 1
A="$A utils"; module breadcrumbs $A || exit 1
A="$A breadcrumbs"; module core_config $A || exit 1
A="$A core_config"; module debugger $A & module gsf_breadcrumbs $A & module instrumentation $A & all || exit 1
