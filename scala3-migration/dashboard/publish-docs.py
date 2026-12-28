# Usage: publish-docs.py <out dir> <name>=<blob url>...   Builds the dashboard's store documents after its JSON files are uploaded.
import datetime, json, os, sys
os.chdir(os.path.dirname(os.path.abspath(__file__)))
out, blobs = sys.argv[1], dict(a.split("=", 1) for a in sys.argv[2:])
info = {
    "modules": ("Scala 3 errors by module", "Error counts measured by scala3-migration/probes/corpus, compiler 3.9.0"),
    "phases": ("Migration phases", "Phase status, kept by hand to match scala3-migration/PLAN.md"),
    "decisions": ("Open decisions", "Open questions with Claude's suggestions, from scala3-migration/PLAN.md"),
    "syntax": ("Syntax support by compiler", "Compile results from scala3-migration/probes/features, with a suggestion for each"),
    "cost": ("Expected migration cost", "Claude's estimated shares, with the evidence for each, from scala3-migration/PLAN.md and LINTS.md"),
    "policy": ("Proposed Scala 3 feature policy", "A proposal, summarised from scala3-migration/LANGUAGE.md"),
    "investigation": ("Investigation steps", "Questions, probes and findings, summarised by Claude from scala3-migration/PLAN.md"),
}
now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
os.makedirs(out, exist_ok=True)
def write(name, doc): json.dump(doc, open(os.path.join(out, name + ".json"), "w"))
for name, url in blobs.items():
    title, description = info[name]
    write(name, {"title": title, "description": description, "fixed": True, "updated": {"at": now, "by": "Claude"},
                 "source": {"kind": "file", "url": url, "name": name + ".json", "format": "json"}})
write("page", {"text": open("index.html").read()})
