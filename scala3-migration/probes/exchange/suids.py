"""suids.py <2.13 list> <Scala 3 list>: which classes could not be exchanged by Java serialization, because their number differs."""
import sys,collections,re
def load(f): return {p[0]:p[1:] for p in (l.rstrip('\n').split('\t') for l in open(f)) if len(p)==4}
a,b=load(sys.argv[1]),load(sys.argv[2]); both=set(a)&set(b); n=collections.Counter(); names=collections.defaultdict(list)
def kind(c):
    if re.search(r'\$\$?anon(fun)?\b|\$anon|\$\d+$',c): return 'anonymous or numbered'
    return 'object' if c.endswith('$') else 'class'
for c in sorted(both):
    how=a[c][0] if a[c][0]==b[c][0] else a[c][0]+' / '+b[c][0]; k=(how,'same' if a[c][1]==b[c][1] else 'differs',kind(c)); n[k]+=1; names[k].append(c)
print(f'{len(both)} serializable classes on both, {len(set(a)-both)} only on 2.13, {len(set(b)-both)} only on Scala 3')
for k,v in n.most_common(0 if '-q' in sys.argv else None): print(f'{v:5} {" | ".join(k)}   e.g. {", ".join(x.split(".")[-1] for x in names[k][:3])}')
lost=[c for c in sorted(both) if a[c][1]==b[c][1] and 'replaced' not in a[c][0] and a[c][2]!=b[c][2]]
print(f'{len(lost)} accept each other\'s data but store different fields: '+', '.join(x.split('.')[-1] for x in lost))
if '-v' in sys.argv:
    for k in names:
        if k[1]=='differs' and 'computed' not in k[0] or '/' in k[0]: print(k,*names[k][:25],sep='\n   ')
