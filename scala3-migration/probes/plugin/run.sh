# run.sh <scala version> [B|loom ...]: builds the plugin and runs every probe against a stock compiler
V=$1; H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}; mkdir -p $S/plug/empty; echo "object E" > $S/plug/empty/E.scala; cd $H
export JAVA_HOME=~/.sdkman/candidates/java/21.0.12+1.1-tem; export PATH=$JAVA_HOME/bin:$PATH
[ -s $S/plug/classpath-$V ] || scala-cli compile --server=false -S $V --dependency org.scala-lang:scala3-compiler_3:$V --print-class-path $S/plug/empty 2>/dev/null | tail -1 > $S/plug/classpath-$V
CP=$(cat $S/plug/classpath-$V); O=$(mktemp -d $S/plug/run-$V-XXXX); mkdir -p $O/{plug,lib,a,b,la,lb}; echo "output: $O"
D(){ java -cp "$CP" dotty.tools.dotc.Main -color:never "$@"; }
D -classpath "$CP" -d $O/plug src/{LateInfo,KeyMembers,StoredFields,NestedEntities,EntityProbe,OptimusEntities,DelayedInitBodies,AutoAsync}.scala || exit 1
cp res/plugin.properties $O/plug/
javac -d $O/lib user/loom.java user/nodeA.java || exit 1; D -classpath "$CP:$O/lib" -d $O/lib user/Lib.scala || exit 1
D -classpath "$CP:$O/lib" -Xplugin:$O/plug -Ycheck:optimus_generatenodemethods -d $O/a user/A.scala || exit 1
D -classpath "$CP:$O/lib:$O/a" -Xplugin:$O/plug -Ycheck:optimus_generatenodemethods -d $O/b user/B.scala || exit 1
java -cp "$CP:$O/lib:$O/a:$O/b" b.Main
X(){ D -classpath "$CP:$O/lib$1" -Xplugin:$O/plug "${@:2}"; }
sub(){ echo "--- $1"; }
sub "synthesized apply is what Args(1) calls"; javap -p -c -cp $O/b 'b.Main$' | grep -oE 'Method a/Args\$?\.(apply|"<init>")[^ ]*' | sort | uniq -c
sub "super and protected targets"; javap -p -c -cp $O/b b.Sub | grep -E 'invoke.*\$queued' | sed 's/^ *[0-9]*: //;s/#[0-9]*//' | sort | uniq -c
mkdir -p $O/{lil,liu,early,api,pa,il,iu,pb,ide,inc/1,inc/2,inc/3,inc/o}
{ sub "inline across runs"; X "" -d $O/il user/InlLib.scala && X ":$O/il" -d $O/iu user/InlUse.scala && java -cp "$CP:$O/lib:$O/il:$O/iu" inluse.Use; } > $O/1.txt 2>&1 &
{ sub "loom metadata, all phases checked"; X "" -P:entityprobe:loom -Ycheck:all -d $O/la user/A.scala > $O/la.log 2>&1 || grep -v '^checking' $O/la.log | head -20
X ":$O/la" -P:entityprobe:loom -Ycheck:all -d $O/lb user/B.scala > $O/lb.log 2>&1 || grep -v '^checking' $O/lb.log | head -20
X "" -P:entityprobe:loom -Ycheck:all -d $O/lil user/InlLib.scala > $O/lil.log 2>&1 && X ":$O/lil" -P:entityprobe:loom -Ycheck:all -d $O/liu user/InlUse.scala > $O/liu.log 2>&1 || grep -hv '^checking' $O/lil.log $O/liu.log | head -20
A=scala.tools.asm; case $CP in */asm-tree-*) A=org.objectweb.asm ;; esac; sed "s/scala.tools.asm/$A/" src/CheckLoom.scala > $O/CheckLoom.scala   # 3.10 uses stock ASM
D -classpath "$CP" -d $O/plug $O/CheckLoom.scala; java -cp "$CP:$O/plug" probe.CheckLoom $O/la $O/lb; java -cp "$CP:$O/plug" probe.CheckLoom $O/lil $O/liu
javap -p -v -cp $O/lb 'b.Main$' | grep -A8 'RuntimeInvisibleAnnotations' | grep -E 'lambdas|lcn'; javap -p -cp $O/lb 'b.Main$' | grep anonfun; } > $O/2.txt 2>&1 & wait
cat $O/1.txt $O/2.txt
{ sub "pipelined: downstream sees only early TASTy"
if D -Y 2>&1 | grep -q early-tasty || D -X 2>&1 | grep -q early-tasty; then
X "" -Yearly-tasty-output $O/early -d $O/pa user/A.scala > $O/pa.log 2>&1 || head -5 $O/pa.log
X ":$O/early" -d $O/pb user/B.scala > $O/pb.log 2>&1 && diff <(java -cp "$CP:$O/lib:$O/a:$O/pb" b.Main) <(java -cp "$CP:$O/lib:$O/a:$O/b" b.Main) && echo "same output as the ordinary build" || grep -A4 Error $O/pb.log | head -20
else echo "no early TASTy option in $V"; fi; } > $O/3.txt 2>&1 &
{ sub "API seen by Zinc"
cp user/InlLib.scala $O/inc/1/X.scala; sed 's/@nodeA def pub/def pub/' user/InlLib.scala > $O/inc/2/X.scala; sed 's/= i + x/= i - x/' user/InlLib.scala > $O/inc/3/X.scala
D -classpath "$CP" -d $O/api src/Api.scala
for i in 1 2 3; do cp $O/inc/$i/X.scala $O/inc/X.scala; java -Dsbt.inc.apidiff.depth=9 -cp "$CP:$O/api" probe.Api -classpath "$CP:$O/lib" -Xplugin:$O/plug -d $O/inc/o $O/inc/X.scala > $O/inc/$i.api 2>&1; done
f(){ cat $O/inc/$1.api; }
f 1 | grep -v 'inherited\|^ *$'; echo "mentions of \$queued: $(f 1 | grep -c queued)"
diff -q <(f 1) <(f 2) > /dev/null && echo "dropping @nodeA: API unchanged" || echo "dropping @nodeA: API changed"; diff -q <(f 1) <(f 3) >/dev/null && echo "body edit: API unchanged" || echo "body edit: API changed"; } > $O/4.txt 2>&1 & wait
cat $O/3.txt $O/4.txt
sub "presentation compiler"; D -classpath "$CP" -d $O/ide src/Ide.scala && java -cp "$CP:$O/ide" probe.Ide user/Ide.scala -classpath "$CP:$O/lib" -Xplugin:$O/plug
