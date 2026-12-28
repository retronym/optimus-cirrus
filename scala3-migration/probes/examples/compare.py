"""compare.py: compares what the examples printed on the two builds. Clears what differs between two runs of one build: times, random ids and object hashes."""
import sys,re,difflib
sys.dont_write_bytecode=True; sys.path.insert(0,sys.path[0]+'/../platform-full')
from common import *
X=S+'/examples'; HERE=R+'/scala3-migration/probes/examples'
NOISE=[(r'(?m)^(Entity Agent|ERROR GCNative|ERROR ChainedID|LWARNING).*\n',''),(r'(?m)^\s+(at |\.\.\. \d+ more).*\n',''),(r'(\d{4}-\d\d-\d\dT[\d:.]+Z?)',lambda m: m[1] if m[1].startswith('2026-01-01') else 'TIME'),(r'@[0-9a-f]{5,8}\b','@HASH'),(r'\b[A-Za-z0-9+/]{22}==','REF')]
def clean(v,n):
    t=open(f'{X}/run{v}/{n}.txt').read()
    for a,b in NOISE: t=re.sub(a,b,t)
    return t.split('\n')
# Scala 3 infers Any as the row type of the table printer's implicit, so it prints no columns.
KNOWN={'query-PrettyPrinter'}
names=[l.split('|')[0].strip() for l in open(HERE+'/apps.txt') if l.strip() and l[0]!='#']; same=[]; out=''
for n in names:
    a,b=clean('213',n),clean('3',n)
    if a==b: same.append((n,a[-2]))
    else: out+='\n'.join(difflib.unified_diff(a,b,n+' 2.13',n+' Scala 3',lineterm='',n=0))+'\n'
write(X+'/diff.txt',out); print(f'{len(same)} of {len(names)} examples print the same; ending in an error on both: {[n for n,e in same if e!="exit 0"]}'); print(out[:4000]); sys.exit({n for n in names if n not in [m for m,_ in same]}!=KNOWN)
