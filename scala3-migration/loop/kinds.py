"""kinds.py KINDS LOG [--left]: the lint gate. KINDS holds one decision for each kind of report, "fix REGEX | reason" or "leave REGEX | reason".

Fails if a report of a kind to fix is left, or if a migration lint reports a kind that nobody has decided about.
--left lists the reports of kinds to leave instead. When the two builds differ, one of them may be the cause."""
import collections, re, sys
rules = [(a, re.compile(r.strip()), why.strip()) for a, r, why in (re.match(r"(fix|leave) (.*?) \| (.*)", l).groups() for l in open(sys.argv[1]) if l.strip() and not l.startswith("#"))]
left = collections.defaultdict(list)
for where, text in re.findall(r"(?m)^(\S+\.scala:\d+): (?:warning|error): (.*)$", open(sys.argv[2]).read()):
    rule = next((x for x in rules if x[1].search(text)), None)
    if "--left" in sys.argv:
        if rule and rule[0] == "leave": left["left alone, " + rule[2]].append((where, text))
    elif rule and rule[0] == "fix": left["to fix: " + rule[2]].append((where, text))
    elif not rule and re.search(r"\[204\d\d\]|Scala 3", text): left["no decision for this kind"].append((where, text))
short = "--left" in sys.argv
for k, xs in sorted(left.items(), key=lambda x: len(x[1])):
    print(f"{k}: {len(xs)}" if short else f"error, {k}: {len(xs)}")
    for where, text in xs[:4 if short and len(xs) > 10 else 20]: print(f"  {where} {text[:300]}")
sys.exit(bool(left) and not short)
