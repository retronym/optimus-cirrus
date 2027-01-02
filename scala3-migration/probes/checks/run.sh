#!/bin/bash
# run.sh: which errors of the 2.13 plugin does Scala 3 report as well?
# cases.txt has one wrong program for each error number. Both compilers get each program on its own. Prints one line for each:
#   number | what is wrong | what 2.13 says | what Scala 3 says
# Needs probes/platform-full in $S3_WORK. ONLY=21002 runs one number. Exits 0 if the result is the one in expected.txt.
H=$(cd $(dirname $0) && pwd); export S3_WORK=${S3_WORK:?}; W=$S3_WORK/checks; rm -rf ${W:?}; mkdir -p $W/src $W/213 $W/3; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin
export J8=$(coursier fetch --intransitive org.scala-lang.modules:scala-java8-compat_3:1.0.2) PYTHONDONTWRITEBYTECODE=1
eval "$(CHECKS=$W python3 $H/setup.py $H)"

mkdir -p $W/many; $J/javac -d $W/many $H/Many.java; N=${N:-5}; ls $W/src/*.scala > $W/files
for i in $(seq 0 $((N-1))); do fs=$(awk "NR%$N==$i" $W/files); [ -z "$fs" ] && continue
  $J/java -Xss16m -Xmx2g -cp $W/many:$L2 Many scala.tools.nsc.Main $W/213 $W/a213 $fs > $W/213.$i.log 2>&1 &
  $J/java -Xss16m -Xmx2g -cp $W/many:$L3 Many dotty.tools.dotc.Main $W/3 $W/a3 $fs > $W/3.$i.log 2>&1 &
done; wait
python3 $H/table.py $W > $W/table.txt; [ -n "$ONLY" ] && { cat $W/table.txt; exit; }
diff $H/expected.txt $W/table.txt && echo "$(wc -l < $W/table.txt) programs, as expected"
