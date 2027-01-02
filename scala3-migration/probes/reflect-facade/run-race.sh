# run-race.sh WORKDIR [tasty-query classes or jar]: eight threads query fresh tasty-query contexts over core's classes; counts rounds with answers one thread does not get.
# WORKDIR is printed by run.sh. The second argument swaps in a patched tasty-query.
H=$(cd $(dirname $0) && pwd); W=$1; S=${S3_WORK:?}; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java; O=$S/corpus/out213; L3=$(cat $S/corpus/libs-3.cp)
D=$(for m in $(ls $O); do printf "$O/$m:"; done)
TQ=${2:-$(ls ~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar)}
mkdir -p $W/race; $J -Xss8m -cp $L3 dotty.tools.dotc.Main -color:never -nowarn -usejavacp -classpath $W/f3:$TQ:$L3 -d $W/race $H/stress/Race.scala || exit 1
$J -Xmx4g -Xss8m -cp $W/race:$W/f3:$TQ:$D$L3 optimus.t.Race own 8 none 25
