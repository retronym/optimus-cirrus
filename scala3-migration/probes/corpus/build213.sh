# b213.sh <module> <dep modules...>: 2.13 baseline of one module; extra scalac flags via X
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}; R=$(git -C $H rev-parse --show-toplevel)/optimus
export JAVA_HOME=~/.sdkman/candidates/java/21.0.12+1.1-tem; export PATH=$JAVA_HOME/bin:$PATH
mkdir -p $S/corpus; m=$1; shift; case $m in stubs) M=$H/stubs;; gsf_breadcrumbs) M=$R/gsf/projects/$m;; *) M=$R/platform/projects/$m;; esac
O=$S/corpus/out213/$m; mkdir -p $O
find $M -path '*/src/main/*' \( -name '*.scala' -o -name '*.java' \) | grep -vE '/scala-3/|loom-on|/resources/' > $S/corpus/$m.srcs
[ -f $H/exclude/$m ] && grep -vFf $H/exclude/$m $S/corpus/$m.srcs > $S/corpus/$m.s2 && cp $S/corpus/$m.s2 $S/corpus/$m.srcs
[ -d $H/override/$m ] && find $H/override/$m -name '*.scala' -o -path "$H/override/$m/*" -name '*.java' >> $S/corpus/$m.srcs
# The public export of Properties lacks two keys that core uses.
if [ $m = breadcrumbs ]; then G=$S/corpus/gen-Properties.scala; f=$(grep crumbs/Properties.scala $S/corpus/$m.srcs)
sed 's/^  val proid = prop\[String\]/&; val nodeStack = prop[String]; val taskId = prop[String]/' $f > $G; sed -i "s|^$f\$|$G|" $S/corpus/$m.srcs; fi
CP=$(cat $S/corpus/libs-2.13.cp); for d in "$@"; do CP="$S/corpus/out213/$d:$CP"; done
IMP=; case $m in stubs|alarms|annotations|scala_compat|spray_json|stagingplugin|core_macro|inputs|entityagent|reflect) ;; *) IMP=-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq;; esac
L=$S/corpus/$m.213.log; : > $L
if grep -q '\.scala$' $S/corpus/$m.srcs; then
java -Xss8m -Xmx3g -cp "$(cat $S/corpus/libs-2.13.cp)" scala.tools.nsc.Main -nowarn -language:_ -Ymacro-annotations $IMP $X -cp "$CP" -d $O @$S/corpus/$m.srcs >> $L 2>&1 || { echo "$m scalac FAIL $(grep -c 'error:' $L)"; exit 1; }
fi
if grep -q '\.java$' $S/corpus/$m.srcs; then grep '\.java$' $S/corpus/$m.srcs > $S/corpus/$m.jsrcs
javac -nowarn -proc:none -XDignore.symbol.file --add-exports java.base/jdk.internal.misc=ALL-UNNAMED --add-exports java.base/jdk.internal.vm=ALL-UNNAMED --add-exports java.management/sun.management=ALL-UNNAMED --add-exports java.base/sun.nio.ch=ALL-UNNAMED -cp "$O:$CP" -d $O @$S/corpus/$m.jsrcs >> $L 2>&1 || { echo "$m javac FAIL"; exit 1; }
fi; echo "$m ok"
