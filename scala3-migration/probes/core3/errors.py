# errors.py LOG [substring]: one line per compile error, or counts per file without a substring.
import re, sys, collections
c = collections.Counter()
for b in re.split(r'(?m)^(?=-- )', open(sys.argv[1]).read()):
    h = b.split('\n')[0]
    if 'Error: ' not in h: continue
    loc = re.sub(r'^.*/src/', '', re.search(r'(\S+\.\w+:\d+:\d+)', h).group(1)) if re.search(r'\.\w+:\d+:\d+', h) else h
    L = [re.sub(r'^\s*\d*\s*\|', '', x).strip() for x in b.split('\n')[1:]]
    L = [x for x in L if x and not re.fullmatch(r'[\^\-| ]+', x) and 'longer explanation' not in x]
    c[loc.split(':')[0]] += 1
    if len(sys.argv) > 2 and sys.argv[2] in loc: print(loc.replace('scala/optimus/', ''), '>>', ' / '.join(L)[:420])
if len(sys.argv) == 2: [print(n, f) for f, n in c.most_common()]
