"""guard.py CONFIG BASE HEAD [--json]: what in a worker's change would make the gates pass without the module being ported.

"stop" goes to a person before anything else happens. "look" is allowed, and is listed for the reviewer. Exits 1 if there is a "stop"."""
import fnmatch, json, re, subprocess, sys
config, base, head = sys.argv[1:4]; c = json.load(open(config))
git = lambda *a: subprocess.run(["git", *a], capture_output=True, text=True, check=True).stdout
flags = []; flag = lambda level, what, where: flags.append({"level": level, "what": what, "where": where})
STOP = [(r"\?\?\?", "??? instead of code"), (r"@nowarn|@SuppressWarnings|-Wconf", "a warning is switched off"), (r"@Ignore\b|\bassume\w*\(|\bpending\b", "a test is skipped"), (r"3\.0-migration", "the lenient source level hides differences")]
LOOK = [(r"\.asInstanceOf\[", "cast"), (r"@unchecked", "@unchecked"), (r"catch \{|\bTry\(", "an exception may be swallowed"), (r"scala\.language\.\w+|-language:", "language import")]
own = c.get("protected", []); mine = [p for m in c["modules"].values() for p in m["paths"]]
for line in git("diff", "--no-renames", "--name-status", base, head).splitlines():
    kind, path = line.split("\t", 1)
    if any(fnmatch.fnmatch(path, p) for p in own): flag("stop", "changes what the work is judged by", path)
    elif not any(path == p or path.startswith(p.rstrip("/") + "/") for p in mine): flag("stop", "changes a file outside the modules", path)
    elif kind == "D": flag("stop", "deletes a file", path)
    elif re.search(r"/scala-(2\.13|3)/", path): flag("look", "code for one compiler only", path)
path = None; added = removed = 0
for line in git("diff", "--no-renames", "-U0", base, head).splitlines():
    if line.startswith("+++ "): path = line[6:]
    elif line.startswith("@@"): at = int(re.search(r"\+(\d+)", line)[1])
    elif line.startswith("+"):
        added += 1
        for level, rules in (("stop", STOP), ("look", LOOK)):
            for r, what in rules:
                if re.search(r, line[1:]) and not re.match(r"\s*(//|\*)", line[1:]): flag(level, what, f"{path}:{at}")
        at += 1
    elif line.startswith("-") and not line.startswith("---"): removed += 1
if removed - added > c.get("max_shrink", 30): flag("stop", f"removes {removed - added} lines more than it adds", "whole change")
if "--json" in sys.argv: print(json.dumps(flags))
else:
    for f in flags: print(f["level"], f["what"], f["where"])
    sys.exit(any(f["level"] == "stop" for f in flags))
