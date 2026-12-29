# Usage: publish-docs.py <out dir> <name>=<blob url>...   Builds the dashboard's store documents after its JSON files are uploaded.
import datetime, json, os, sys
os.chdir(os.path.dirname(os.path.abspath(__file__)))
out, blobs = sys.argv[1], dict(a.split("=", 1) for a in sys.argv[2:])
info = {
    "now": ("Current work", "What Claude is working on in this session, updated as steps finish"),
    "timeline": ("Overall status", "Steps of the spike and phases of the migration, kept by hand to match scala3-migration/PLAN.md"),
    "shim": ("Cross-version reflection: coverage", "What scala3-migration/probes/reflect-facade supports, read from its code by Claude"),
    "routes": ("Ways to replace runtime reflection", "Claude's proposal for which code takes which route"),
    "ports": ("Ports side by side", "2.13 plugin and macro code next to its Scala 3 version, quoted from this repo, with line counts from a script and notes by Claude"),
    "items": ("Findings, risks and work", "Written by Claude in scala3-migration/dashboard/build-findings.py, from the probes and PLAN.md. Risk levels are estimates"),
    "links": ("How the findings connect", "Which test led to which finding, risk and work item, from build-findings.py"),
    "gaps": ("Incremental compilation gaps", "Results of scala3-migration/probes/zinc on Scala 3.10.1 and 2.13.18, with the state of each fix"),
    "silent": ("Behaviour changes without a compile error or warning", "Written by Claude from the probes, LINTS.md and the port of OBT"),
    "lints": ("Constructs to remove on 2.13", "Copied from scala3-migration/LINTS.md; counts from probes/lints"),
    "modules": ("Scala 3 errors by module", "Error counts measured by scala3-migration/probes/corpus, compiler 3.9.0"),
    "phases": ("Migration phases", "Phase status, kept by hand to match scala3-migration/PLAN.md"),
    "syntax": ("Syntax support by compiler", "Compile results from scala3-migration/probes/features, with a suggestion for each"),
    "cost": ("Expected migration cost", "Claude's estimated shares, with the evidence for each, from scala3-migration/PLAN.md and LINTS.md"),
    "policy": ("Proposed Scala 3 feature policy", "A proposal, summarised from scala3-migration/LANGUAGE.md"),
}
now = datetime.datetime.now(datetime.timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")
os.makedirs(out, exist_ok=True)
def write(name, doc): json.dump(doc, open(os.path.join(out, name + ".json"), "w"))
for name, url in blobs.items():
    title, description = info[name]
    write(name, {"title": title, "description": description, "fixed": True, "updated": {"at": now, "by": "Claude"},
                 "source": {"kind": "file", "url": url, "name": name + ".json", "format": "json"}})
write("page", {"text": open("index.html").read()})
