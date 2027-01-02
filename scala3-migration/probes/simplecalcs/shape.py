"""Prints superclass, members and annotations of a class from javap -p -v, sorted, without code."""
import re, sys
out, member = [], None
lines = sys.stdin.read().split("\n")
for i, l in enumerate(lines):
    if re.match(r"(public |final |abstract )*(class|interface) ", l): print(re.sub(r"\s*\{$", "", l)); member = "class"
    elif re.match(r"  [\w].*;$", l): member = l.strip(); out.append(member)
    elif re.match(r"^Runtime", l): member = "class"
    elif member and re.match(r"^\s+(optimus|scala)\.[\w.$]+(\(|$)", l) and "ScalaSignature" not in l and "Code" not in l:
        extra = "".join(x.strip() for x in lines[i + 1:i + 8] if "=" in x and l.endswith("(")) if l.strip().endswith("(") else ""
        body = []
        if l.strip().endswith("("):
            for x in lines[i + 1:]:
                if x.strip() == ")": break
                body.append(x.strip())
        out.append(f"{member}  @{l.strip().rstrip('(')}({' '.join(body)})")
print("\n".join("  " + x for x in sorted(set(out))))
