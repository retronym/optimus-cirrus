# run.sh: what each class of core, priql, the dal, platform and profiler modules and the examples calls, in the 2.13 build and in the Scala 3 one.
#   nodes      the calls that the agent is told are nodes, and how many lambdas are lifted
#   implicits  how often each implicit member is used, so that an implicit that Scala 3 resolves differently shows up
#   stubs      calls that reach a method which throws unless the plugin replaces the call. stubs/ calls all of these methods.
# expected.txt holds the known differences. PLAN.md explains them. Exits 0 if there are no others.
# Needs probes/corpus in $REF_WORK or $S3_WORK, and probes/core3, probes/priql3, probes/platform-full and probes/examples in $S3_WORK. About 10 seconds.
H=$(cd $(dirname $0) && pwd); export S3_WORK=${S3_WORK:?} PYTHONDONTWRITEBYTECODE=1 J8=x; W=$(mktemp -d $S3_WORK/calls.XXXX); J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin
eval "$(cd $H/../platform-full && python3 -c "
from common import *
P2=':'.join([O+'/'+m for m in ('entityplugin','spray_json','utils','collections','alarms','scala_compat','annotations','stagingplugin','core_macro')]+[j for j in L2.split(':') if not any(x in j for x in ('scala-library','scala-reflect','scala-compiler'))])
print('L2='+L2);print('L3='+L3);print('Q='+Q);print('P2='+P2);print('C2='+W+'/out213/platform:'+cp213('platform'));print('C3='+W+'/out3/platform:'+cp3('platform'));print('IMPORTS='+IMPORTS);print('A='+':'.join([W+'/out213/'+m for m in DEPS]+[Q+'/out213',W+'/../examples/out213',O+'/core']));print('B='+':'.join([W+'/out3/'+m for m in DEPS]+[Q+'/out',W+'/../examples/out3',C+'/out']))")"
# The implicits of the sources, without names that ordinary members share, and those of the library that are used most.
{ (cd $H/../../../optimus/platform/projects; grep -rhoE 'implicit( final| lazy)*( def| val| object| class| case object) +\w+' --include='*.scala' . | awk '{print $NF}' | grep -vxE 'apply|is|Byte|Double|Float|Int|Long|Short|StringOps')
  printf '%s\n' augmentString intWrapper longWrapper doubleWrapper ordered comparatorToOrdering identityOrdering IeeeOrdering TotalOrdering DeprecatedDoubleOrdering BigDecimalIsFractional DoubleIsFractional IntIsIntegral LongIsIntegral; } | sort -u > $W/names
check() { $J/java -cp $(tr : '\n' <<< $L2 | grep asm | paste -sd:) $H/../core3/CallCheck.java $1 $W/names $A $B > $W/$1; }
stubs() { $J/java -cp $(tr : '\n' <<< $L2 | grep asm | paste -sd:) $H/StubCheck.java $1 > $W/stubs.$2; }
mkdir $W/s2 $W/s3
{ $J/java -Xss16m -cp $L2 scala.tools.nsc.Main -nowarn -language:_ $IMPORTS -Xplugin:$P2 -P:entity:enableStaging:true -P:entity:loom:true -cp $C2 -d $W/s2 $H/stubs/*.scala; stubs $W/s2:$A 2; } &
{ $J/java -Xss16m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn $IMPORTS -Xplugin:$Q/plug -P:entityprobe:optimus -P:entityprobe:loom -source:3.0-migration -Ycheck:all -classpath $C3 -d $W/s3 $H/stubs/*.scala | grep -v ^checking; stubs $W/s3:$B 3; } &
check nodes & check implicits & wait
for k in nodes implicits; do sed "s/^/$k | /" $W/$k; done > $W/all; tail -1 $W/nodes; tail -1 $W/implicits
[ -e $W/s2/stubs/Stubs.class ] && [ -e $W/s3/stubs/Stubs.class ] && ! grep -h "^stubs/" $W/stubs.? && diff $W/stubs.2 $W/stubs.3 || exit 1
diff <(grep -v 'classes\. Only' $W/all) $H/expected.txt && [ $(grep -c 'classes\. Only' $W/all) = 2 ] && echo "$(wc -l < $H/expected.txt) known differences, no others"
