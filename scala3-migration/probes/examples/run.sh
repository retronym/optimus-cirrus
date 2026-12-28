#!/usr/bin/env bash
# run.sh: compiles examples_platform and the talk with both compilers, then compares the two builds:
#   property infos   every one that either build creates, with its class and flags
#   links            references that would fail when run
#   output           what each program in apps.txt prints, against an in-memory DAL
# Needs probes/platform-full built in $S3_WORK, and $REF_WORK and $J8 as there. SKIP_BUILD=1 keeps the last build. Exits 0 if there is no difference.
set -u; export PYTHONDONTWRITEBYTECODE=1; H=$(cd $(dirname $0) && pwd); X=${S3_WORK:?set S3_WORK to a scratch directory}/examples; J=~/.sdkman/candidates/java/21.0.12+1.1-tem/bin; fail=0
[ -n "${SKIP_BUILD:-}" ] || { python3 $H/build.py 213 & a=$!; python3 $H/build.py 3 -Ycheck:all -Xcheck-macros > $X.log3 & b=$!; wait $a || exit 1; wait $b || { cat $X.log3; exit 1; }; tail -1 $X.log3; }
ASM=$(tr : '\n' < $X/cp213 | grep '/asm' | paste -sd:)
echo '== property infos'; $J/java -cp $ASM $H/../core3/InfoCheck.java $X/out213 $X/out3 | cut -c1-200 | tail -4
echo '== links'; $J/java -cp $ASM $H/../core3/LinkCheck.java $(cat $X/cp3) $X/out3 > $X/links.txt; grep MEMBER $X/links.txt && fail=1; tail -1 $X/links.txt
echo '== output'; python3 $H/run.py 213 > $X/run213.log && python3 $H/run.py 3 > $X/run3.log && python3 $H/compare.py || fail=1
exit $fail
