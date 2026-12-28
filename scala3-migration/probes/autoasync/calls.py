"""How each node of Cases runs its closures: takes javap output, and prints a line for each method that uses asynchronous collections or node variants."""
import re, sys
uses, name = {}, None
for l in sys.stdin:
    if re.match(r'  \S.*\(.*\).*;$', l):
        n = re.search(r'([\w$]+)\(', l).group(1)
        name = re.sub(r'\$+(anonfun|adapted|queued|newNode|\d).*|\$$', '', re.sub(r'^\$anonfun\$', '', n))
    c = re.search(r'AsyncInternals\$\.(par|seq):|Variants\$\.([\w$]+):\(.*NodeFunction', l)
    if c: uses.setdefault(name, []).append(c.group(1) or 'node variant of ' + c.group(2).split('$')[0])
for n in sorted(uses): print(n, ', '.join(sorted(uses[n])))
