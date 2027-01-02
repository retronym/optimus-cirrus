#!/bin/bash
# usage: run3.sh ; compiles macros+runtime, then user/, with 3.9.0
W=$(cd "$(dirname "$0")" && pwd); J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java
CP=$(cat ${S3_WORK:?}/corpus/libs-3.cp); mkdir -p $W/out3t/{lib,user}
SC="$J $DBG -Xss8m -cp $CP dotty.tools.dotc.Main -color:never -usejavacp -nowarn"
$SC -d $W/out3t/lib $W/common/*.scala $W/scala-3t/*.scala && $SC -cp $W/out3t/lib $FLAGS -d $W/out3t/user $W/user/*.scala && $J -cp $W/out3t/lib:$W/out3t/user:$CP user.Queries > $W/tree-3t.txt
