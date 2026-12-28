V=$1; H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}; mkdir -p $S/plug/empty; echo "object E" > $S/plug/empty/E.scala; cd $H; 
[ -s $S/plug/cp-$V ] || scala-cli compile --server=false -S 3.9.0 --dependency org.scala-lang:scala3-compiler_3:$V --print-class-path $S/plug/empty 2>/dev/null | tail -1 > $S/plug/cp-$V
CP=$(cat $S/plug/cp-$V); O=$(mktemp -d $S/plug/run-$V-XXXX); mkdir -p $O/{plug,lib,a,b}
D(){ java -cp "$CP" dotty.tools.dotc.Main -color:never "$@"; }
D -classpath "$CP" -d $O/plug src/EntityProbe.scala || exit 1
cp res/plugin.properties $O/plug/
D -classpath "$CP" -d $O/lib user/Lib.scala || exit 1
D -classpath "$CP:$O/lib" -Xplugin:$O/plug -d $O/a user/A.scala || exit 1
D -classpath "$CP:$O/lib:$O/a" -Xplugin:$O/plug -d $O/b user/B.scala || exit 1
java -cp "$CP:$O/lib:$O/a:$O/b" b.Main; javap -p -cp "$O/a:$O/lib:$CP" a.Foo 'a.Foo$'
