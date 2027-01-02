# test.sh: the loop on a toy repository, where a "module" is a text file, porting is replacing "old" with "new", and the worker is a
# script. Checks the decisions of loop.py and guard.py, with no compiler and no agent. A few seconds.
set -e
H=$(cd $(dirname $0) && pwd); T=$(mktemp -d); trap 'rm -rf "$T"' EXIT; export LOOP_STATE=$T/state PYTHONDONTWRITEBYTECODE=1
export GIT_AUTHOR_NAME=t GIT_AUTHOR_EMAIL=t@example.org GIT_COMMITTER_NAME=t GIT_COMMITTER_EMAIL=t@example.org
git init -q -b main $T/r; cd $T/r; r=0
for m in base clean mid top lazy sneaky asks stray bug1 bug2 bug3; do mkdir -p $m; echo "old $m" > $m/a.txt; done
echo "new clean" > clean/a.txt; echo results > expected.txt
for m in bug1 bug2 bug3; do echo "old $m plugin-bug" > $m/a.txt; done
cat > worker.sh <<'W'
f=$LOOP_MODULE/a.txt; commit() { git add -A; git commit -qm "$LOOP_MODULE $LOOP_ATTEMPT"; }
case $LOOP_MODULE in
  lazy) ;;                                                     # does nothing
  sneaky) sed -i s/old/new/ $f; echo changed > expected.txt; commit ;;  # changes what it is judged by
  asks) echo "Which of the two?" > $(dirname $LOOP_TASK)/question.md ;;
  stray) sed -i s/old/new/ $f ;;                               # does not commit
  mid) if [ $LOOP_ATTEMPT = 1 ]; then echo "old again" > $f; else grep -q "error: old again" $LOOP_TASK && echo "new mid" > $f; fi; commit ;;  # needs the output of the first try
  *) sed -i s/old/new/ $f; commit ;;
esac
W
cat > config.json <<'C'
{"base": "main", "attempts": 3, "parallel": 3, "same_cause": 3, "protected": ["expected.txt", "*.json", "worker.sh"],
 "stages": [{"name": "pin", "gates": ["test -f $LOOP_MODULE/a.txt"]},
            {"name": "compile", "order": "deps", "gates": ["! grep -hE 'old' $LOOP_MODULE/a.txt | sed 's/^/error: /' | grep .", "! grep -q plugin-bug $LOOP_MODULE/a.txt || { echo error: internal error in $LOOP_MODULE/a.txt; exit 1; }"]}],
 "worker": "bash worker.sh", "land": "git rebase -q $LOOP_BASE && git push -q . HEAD:$LOOP_BASE",
 "modules": {"base": {"paths": ["base"]}, "clean": {"paths": ["clean"]}, "mid": {"paths": ["mid"], "deps": ["base"]}, "top": {"paths": ["top"], "deps": ["mid"]}, "above": {"paths": ["above"], "deps": ["lazy"]},
  "lazy": {"paths": ["lazy"]}, "sneaky": {"paths": ["sneaky"]}, "asks": {"paths": ["asks"]}, "stray": {"paths": ["stray"]}, "bug1": {"paths": ["bug1"]}, "bug2": {"paths": ["bug2"]}, "bug3": {"paths": ["bug3"]}}}
C
mkdir above; echo "old above" > above/a.txt; git add -A; git commit -qm start; git checkout -q --detach
loop() { python3 $H/loop.py $T/r/config.json "$@"; }
expect() { if grep -qE "$2" <<< "$1"; then echo "ok    $3"; else echo "WRONG $3: no /$2/"; r=1; fi; }
out=$(loop run); all=$(loop status)
expect "$out" "clean.compile: done, already passes" "a module that passes needs no worker"
expect "$all" "^top .*compile done" "modules land after what they depend on"
expect "$out" "mid.compile: review, passes after 2 attempts" "the worker gets the output of the gate that failed"
expect "$out" "lazy.compile: escalated, attempt 1 changed nothing" "no progress goes to a person"
expect "$all" "^above .*compile waiting" "what depends on an escalated module waits"
expect "$out" "sneaky.compile: escalated, guard: changes what the work is judged by" "a worker can't change what judges it"
expect "$out" "asks.compile: escalated, question: Which of the two" "a question goes to a person"
expect "$out" "stray.compile: escalated, the worker left changes" "uncommitted changes are not judged"
expect "$out" "paused compile: the same cause in 3 modules" "a shared cause stops the stage"
expect "$(git show main:expected.txt)" "^results$" "nothing that was escalated is merged"
# Someone changes a finished module, and a person fixes the escalated one.
git checkout -q main; echo "old again" > base/a.txt; echo "new lazy" > lazy/a.txt; for m in bug1 bug2 bug3; do echo "new $m" > $m/a.txt; done; git commit -qam drift; git checkout -q --detach
expect "$(loop status)" "^base .*pin ready" "a change to a finished module has it judged again"
out=$(loop run); expect "$out" "lazy.compile: done, already passes" "a module that a person fixed is found to be finished"
expect "$(loop status)" "^above .*compile done" "and what waited for it goes on"
expect "$(loop status)" "^base .*compile done" "drift is repaired"
rm -rf $T/state/state; loop run > /dev/null; expect "$(loop status)" "^top .*compile done" "without its records, the loop finds what is finished"
# The guard on its own.
git checkout -q -b g main; printf 'def f = ???\nval x = y.asInstanceOf[Int]\n// ??? in a comment\n' >> base/a.txt; git commit -qam g
g=$(python3 $H/guard.py config.json main g || true); expect "$g" "^stop \?\?\? instead of code base/a.txt:2$" "??? stops"; expect "$g" "^look cast base/a.txt:3$" "a cast is listed for the reviewer"
expect "$(wc -l <<< "$g")" "^ *2$" "a comment is not code"
exit $r
