# run-dynamic.sh: reflection that starts from a runtime Class or value, on classes from 2.13.18 and 3.9.0.
# scala-reflect cannot load the 3.9 library, so its part reads the Scala 3 classes with the 2.13 library.
H=$(cd $(dirname $0) && pwd)/dynamic; S=${S3_WORK:?}; W=$(mktemp -d $S/dynamic.XXXX); J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java
L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); mkdir $W/{s2,s3,r}
# Scala 3 classes refer to scala.deriving.Mirror, which is outside the 2.13 library.
R3=$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/org/scala-lang/scala3-library_3/3.3.*/*.jar | tail -1)
$J -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -usejavacp -d $W/s2 $H/Model.scala $H/Java.scala &
$J -Xss8m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -usejavacp -d $W/s3 $H/Model.scala $H/Java.scala &
$J -Xss8m -cp $L2 scala.tools.nsc.Main -nowarn -usejavacp -d $W/r $H/Reflect.scala & wait
$J -cp $W/s2:$L2 d.JavaOps > $W/j2.txt 2>&1 & $J -cp $W/s3:$L3 d.JavaOps > $W/j3.txt 2>&1 &
$J -cp $W/s2:$L3:$L2 d.JavaOps > $W/j23.txt 2>&1 &
$J -cp $W/r:$W/s2:$L2 ReflectOps > $W/r2.txt 2>&1 & $J -cp $W/r:$W/s3:$L2:$R3 ReflectOps > $W/r3.txt 2>&1 & $J -cp $W/r:$W/s2:$L3:$L2 ReflectOps > $W/r23.txt 2>&1 & wait
echo "== Java reflection and Jackson, 2.13"; cat $W/j2.txt; echo "== changes on Scala 3"; diff $W/j2.txt $W/j3.txt | grep '^[<>]'
echo "== changes for 2.13 classes on the 3.9 library"; diff $W/j2.txt $W/j23.txt | grep '^[<>]'
echo "== scala-reflect, 2.13 classes"; cat $W/r2.txt; echo "== Scala 3 classes, 2.13 library"; cat $W/r3.txt
echo "== 2.13 classes, 3.9 library"; head -4 $W/r23.txt | cut -c1-200
