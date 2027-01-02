import re,sys
def load(f):
    d={}
    for b in open(f).read().split('### ')[1:]:
        n,_,r=b.partition('\n'); d[n]=r
    return d
a,b=(load(f) for f in (sys.argv[1:] or ['tree-2.13.txt','tree-3.txt']))
for n in a: print(('MATCH  ' if a[n]==b.get(n) else 'DIFFER ')+n+('  (neither reified)' if a[n]==b.get(n) and 'NOT REIFIED' in a[n] else ''))
print(len(a),'queries,',sum(a[n]==b.get(n) for n in a),'match; results differ:',[n for n in a if a[n].split('  => ')[-1]!=b[n].split('  => ')[-1]])
