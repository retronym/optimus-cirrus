# early.sh [scala version ...]: whether an edit that no other module can see changes the early output, by which OBT keys downstream scopes.
S=${S3_WORK:?set S3_WORK to a scratch directory}/zinc; cd $S; export JAVA_HOME=${JAVA21_HOME:-~/.sdkman/candidates/java/21.0.12+1.1-tem}; export PATH=$JAVA_HOME/bin:$PATH
src(){ case $1 in
  base)    printf 'package a\nclass A { def f(x: Int): Int = x + 1; private def p: Int = 2 }\n' ;;
  body)    printf 'package a\nclass A { def f(x: Int): Int = x + 2; private def p: Int = 2 }\n' ;;
  comment) printf 'package a\n// a comment\nclass A { def f(x: Int): Int = x + 1; private def p: Int = 2 }\n' ;;
  sig)     printf 'package a\nclass A { def f(x: Int): Long = x + 1; private def p: Int = 2 }\n' ;; esac; }
for V in ${@:-2.13.18 3.10.1}; do [ -s cp-$V ] || { echo "run run.sh $V first"; exit 1; }; CP=$(paste -sd: cp-$V)
  case $V in 2.*) M=scala.tools.nsc.Main ;; *) M=dotty.tools.dotc.Main ;; esac
  for k in base base body comment sig; do O=$(mktemp -d early-XXXX); mkdir $O/{o,x}; src $k > $O/A.scala   # base twice: the output is reproducible
    (cd $O; java -cp "$CP" $M -Ypickle-write $PWD/e.jar -classpath "$CP" -d o A.scala; cd x; unzip -qo ../e.jar)
    H=$(cd $O/x; find . -type f ! -name MANIFEST.MF | sort | xargs shasum | shasum); case $k in base) B=$H ;; esac
    [ "$H" = "$B" ] && echo "$V $k: same" || echo "$V $k: changed"; done; done
