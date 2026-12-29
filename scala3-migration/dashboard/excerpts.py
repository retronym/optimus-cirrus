# Checks that each excerpt in ports.json is still in the file it cites, and corrects its line numbers and those of its notes. Lists the
# excerpts that no longer match. "python3 excerpts.py <id> <old|new> <path> <ranges>" takes an excerpt afresh, with ranges such as 3-9,12-14;20-25,
# where a comma skips lines and a semicolon starts another block.
import json, os, sys, textwrap
os.chdir(os.path.dirname(os.path.abspath(__file__)))
P = json.load(open("ports.json"))
def lines(path): return open("../../" + path).read().split("\n")
def ranges(s): return [[tuple(int(x) for x in (r.split("-") * 2)[:2]) for r in b.split(",")] for b in s.split(";")]
def show(bs): return ";".join(",".join(f"{a}-{b}" for a, b in rs) for rs in bs)
def notes(p, side): return [n for n in P if n["kind"] == "note" and n["id"] == p["id"] and n["part"] == p["part"] and n["side"] == ("2.13" if side == "old" else "Scala 3")]
pairs = [p for p in P if p["kind"] == "pair"]
if len(sys.argv) == 5:
    id, side, path, spec = sys.argv[1:]
    p = next(p for p in pairs if p["id"] == id); src = lines(path)
    p[side + "_path"], p[side + "_lines"] = path, show(ranges(spec))
    p[side + "_code"] = "\n;;\n".join(textwrap.dedent("\n…\n".join("\n".join(src[a - 1:b]) for a, b in rs)) for rs in ranges(spec))
stale = 0
for p in pairs:
    for side in ("old", "new"):
        if not p[side + "_path"]: continue
        src = [l.strip() for l in lines(p[side + "_path"])]; moved, new, ok = {}, [], True
        blocks = p[side + "_code"].split("\n;;\n"); old = ranges(p[side + "_lines"])
        for block, rs in zip(blocks, old):
            rows, out, at = [l.strip() for l in block.split("\n")], [], 0
            for a, b in rs:
                while at < len(rows) and rows[at] == "…": at += 1
                want = rows[at:at + b - a + 1]; at += len(want)
                hits = [i + 1 for i in range(len(src)) if src[i:i + len(want)] == want]
                if len(want) != b - a + 1 or not hits: ok = False; break
                n = min(hits, key=lambda h: abs(h - a)); out.append((n, n + b - a)); moved.update({a + k: n + k for k in range(b - a + 1)})
            new.append(out)
        if not ok or len(blocks) != len(old): print("no longer matches:", p["id"], side); stale += 1; continue
        if show(new) != show(old): print("moved:", p["id"], side); p[side + "_lines"] = show(new)
        for n in notes(p, side):
            if int(n["line"]) not in moved: print("note outside its excerpt:", p["id"], side, n["line"], n["text"][:60]); stale += 1
            else: n["line"] = str(moved[int(n["line"])])
json.dump(P, open("ports.json", "w"), indent=1, ensure_ascii=False); sys.exit(stale > 0)
