# run.sh: four surprises of Scala 3.9.0 that porting the buildtool turned up.
#   Names       the class that an import names. -source:3.0-migration picks the one in the enclosing package instead, with only a warning
#   Constraint  a compiler self-check that fails on valid code
#   TraitFields  the generic signature of a private val of a trait, which the class file lacks. Reflection sees List instead of List<String>
#   StructuralArray  a structural call with an array argument, which crashes the compiler
H=$(cd $(dirname $0) && pwd); S=${S3_WORK:?set S3_WORK to a scratch directory}; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java
L2=$(cat $S/corpus/libs-2.13.cp); L3=$(cat $S/corpus/libs-3.cp); W=$(mktemp -d); mkdir $W/{2,3,m,c,a}
$J -cp $L2 scala.tools.nsc.Main -nowarn -cp $L2 -d $W/2 $H/Names*.scala; echo "2.13:               $($J -cp $W/2:$L2 p.format.Use)"
s3() { $J -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -classpath $L3 "$@"; }
s3 -d $W/3 $H/Names*.scala; echo "Scala 3:            $($J -cp $W/3:$L3 p.format.Use)"
s3 -source:3.0-migration -d $W/m $H/Names*.scala; echo "Scala 3, migration: $($J -cp $W/m:$L3 p.format.Use)"
mkdir $W/t2 $W/t3; $J -cp $L2 scala.tools.nsc.Main -nowarn -cp $L2 -d $W/t2 $H/TraitFields.scala; s3 -d $W/t3 $H/TraitFields.scala
for v in 2 3; do echo "fields of a trait, $v:"; ${J}p -p -cp $W/t$v C | grep 'private.* java.util.List'; done
s3 -Ycheck:typer -d $W/c $H/Constraint.scala 2>&1 | grep -m1 -A1 Assertion
s3 -d $W/a $H/StructuralArray.scala 2>&1 | grep -m1 MatchError
rm -r $W
