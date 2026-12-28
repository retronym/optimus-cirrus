# now.py STEP=STATE[:NOTE]... -- LOG: update the "Working on now" row in now.json. States: Done, Working, Problem, To do.
import datetime, json, os, sys
os.chdir(os.path.dirname(os.path.abspath(__file__)))
rows = json.load(open("now.json")) if os.path.exists("now.json") else []
i = sys.argv.index("--") if "--" in sys.argv else len(sys.argv)
for a in sys.argv[1:i]:
    step, v = a.split("=", 1); state, _, note = v.partition(":")
    r = next(r for r in rows if r["kind"] == "step" and r["step"] == step)
    r["state"] = state; r["note"] = note or r["note"]
for text in sys.argv[i + 1:]:
    rows.insert(0, dict(kind="log", step="", state="", note=text, item="", at=datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")))
steps = [r for r in rows if r["kind"] == "step"]; log = [r for r in rows if r["kind"] == "log"][:12]
json.dump(steps + log, open("now.json", "w"), indent=1)
