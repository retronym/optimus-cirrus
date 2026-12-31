# obt-gate.sh pin|lint|compile|compare: the gates of three modules of the buildtool, run by loop.py in the worker's checkout.
# Needs probes/obt and what it needs ($S3_WORK, $REF_WORK), $OBT_LIBS with its jiblibs.txt, and $LINT_PLUGIN, the plugin built from probes/lints.
export OBT_WORK=$LOOP_WORK; mkdir -p $OBT_WORK/lint; cp $OBT_LIBS/jiblibs.txt $OBT_WORK/; ln -sfn $LINT_PLUGIN $OBT_WORK/lint/plugin
cd scala3-migration/probes/obt || exit 1; r=$OBT_WORK/results
case $1 in
  pin) python3 build.py 213 $LOOP_DEPS && python3 test.py 213 $LOOP_DEPS > $OBT_WORK/pin; x=$?; cat $OBT_WORK/pin; [ $x = 0 ] || exit 1
    # Without tests nothing below shows a change in behaviour. A person decides which modules may pass like that.
    [ $LOOP_MODULE = core ] || ! tail -1 $OBT_WORK/pin | grep -q '(0 tests)' || { echo "error: $LOOP_MODULE has no tests"; exit 1; } ;;
  lint) python3 lint.py $LOOP_MODULE > /dev/null; grep -q . $OBT_WORK/lint/$LOOP_MODULE.log && python3 $LOOP_HERE/kinds.py $LOOP_HERE/obt-kinds.txt $OBT_WORK/lint/$LOOP_MODULE.log ;;
  compile) python3 build.py 3 $LOOP_DEPS || { cat $OBT_WORK/log/3.*; exit 1; } ;;
  compare)
    # On failure, also show the reports that were left alone: one of them may name the cause.
    left() { echo; python3 $LOOP_HERE/kinds.py $LOOP_HERE/obt-kinds.txt $OBT_WORK/lint/$LOOP_MODULE.log --left; }
    python3 test.py 3 $LOOP_DEPS || { left; exit 1; }
    mkdir -p $r/{213,3}; diff -r $r/213 $r/3 > $r/diff || { echo "error: $(grep -c '^[<>]' $r/diff) recorded lines differ, < is 2.13"; head -40 $r/diff; left; exit 1; } ;;
esac
