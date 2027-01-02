#!/bin/bash
# usage: run213.sh ; compiles macros+runtime, then user/, with 2.13.18
W=$(cd "$(dirname "$0")" && pwd); J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java
CP=$(cat ${S3_WORK:?}/corpus/libs-2.13.cp); mkdir -p $W/out213/{lib,user}
SC="$J -Xss8m -cp $CP scala.tools.nsc.Main -usejavacp -language:experimental.macros,existentials,higherKinds,postfixOps,implicitConversions -Wconf:any:s"
$SC -d $W/out213/lib $W/common/*.scala $W/scala-2.13/*.scala && $SC -Xsource:3 -cp $W/out213/lib -d $W/out213/user $W/user/*.scala && $J -cp $W/out213/lib:$W/out213/user:$CP user.Queries > $W/tree-2.13.txt
