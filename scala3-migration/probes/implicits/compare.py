"""compare.py <dump of 2.13> <dump of Scala 3>: pairs the implicits inserted at each call by file and position and prints those that differ.
A call is paired by its exact end first, then by line and name, for text that one build has shifted. Result lines: kind | file:line | call | 2.13 | Scala 3
  instance   another implicit
  types      the same implicits with other type arguments
  only 2.13, only 3   no implicit was inserted there by the other compiler"""
import sys,re,collections
def place(p):
    """The path below the source folder, and whether that folder is for one compiler only."""
    m=re.match(r'.*?/(scala|scala-2\.13|scala-3|java)/(.*)','/'+p)
    return (m[2],'-' in m[1]) if m else (p.split('/')[-1],False)
OWN=collections.Counter()   # in files that only one compiler sees
def tidy(s):
    s=re.sub(r'evidence\$\d+','evidence',s)
    s=re.sub(r'\bjava\.lang\.(String|Object)\b',r'\1',s); s=re.sub(r'\bscala\.Predef\.(Map|Set)\b',r'scala.collection.immutable.\1',s); s=re.sub(r'\bscala\.Predef\.String\b','String',s); s=re.sub(r'\bscala\.runtime\.TypeBox\.CAP\b|(?<![\w.])_\$\d+','_',s); s=s.replace('scala.AnyRef','Object')
    s=re.sub(r'[\w.]+\.evidence\b','evidence',s); s=re.sub(r'[\w.]*TypeTag\.materialize','typetag',s)
    return s.replace('.package.','.').replace('`','')
def read(f):
    out=[]
    for l in open(f):
        p,line,a,b,kind,name,ident,full=l.rstrip('\n').split('\t')
        p,own=place(p)
        if own: OWN[f]+=1; continue
        out.append((p,int(line),int(a),int(b),kind,tidy(name),tidy(ident),tidy(full)))
    return out
def pair(x,y):
    pairs=[]
    for key in(lambda e:(e[0],e[2],e[3],e[4],e[5]),lambda e:(e[0],e[2],e[3],e[4]),lambda e:(e[0],e[1],e[4],e[5],e[6]),lambda e:(e[0],e[1],e[4],e[5]),lambda e:(e[0],e[1]-0,e[4])):
        d=collections.defaultdict(list)
        for e in y: d[key(e)].append(e)
        rest=[]
        for e in x:
            q=d.get(key(e))
            if q:
                # among candidates at one place, prefer the one that agrees
                m=next((c for c in q if c[7]==e[7]),None) or next((c for c in q if c[6]==e[6]),q[0]); q.remove(m); pairs.append((e,m))
            else: rest.append(e)
        x=rest; y=[e for q in d.values() for e in q]
    return pairs,x,y
def near(x,y):
    """Pairs what is left by its value and the nearest line: for text that one build has shifted by some lines."""
    pairs=[]
    for full in(7,6):
        rest=[]
        for e in x:
            q=[c for c in y if c[0]==e[0] and c[4:6]==e[4:6] and c[full]==e[full] and abs(c[1]-e[1])<=80]
            if q: m=min(q,key=lambda c:abs(c[1]-e[1])); y.remove(m); pairs.append((e,m))
            else: rest.append(e)
        x=rest
    return pairs,x,y
def expected(k,e):
    """Differences by design, counted apart."""
    if k=='only 2.13' and e[5]=='orNull': return 'orNull takes no implicit in the library of Scala 3.9'
    if e[5] in('newArray','newGenericArray'): return 'new Array[T], which each compiler writes in its own way'
    if k=='only 3' and e[4]=='arg' and 'tag' not in e[6] and re.fullmatch(r'\w+(; \w+)*',e[6]): return 'a constructor or a generated method passes on its own implicit parameters'
def main():
    x,y=read(sys.argv[1]),read(sys.argv[2]); fx={e[0] for e in x}; fy={e[0] for e in y}; both=fx&fy
    pairs,a,b=pair([e for e in x if e[0] in both],[e for e in y if e[0] in both]); more,a,b=near(a,b); pairs+=more; rows=[]
    for e,f in pairs:
        if e[6]!=f[6]: rows.append(('instance',e,e[6],f[6],e[7],f[7]))
        elif e[7]!=f[7]: rows.append(('types',e,e[7],f[7],e[7],f[7]))
    rows+=[('only 2.13',e,e[6],'',e[7],'') for e in a]+[('only 3',e,'',e[6],'',e[7]) for e in b]
    design=collections.Counter(expected(r[0],r[1]) for r in rows); rows=[r for r in rows if not expected(r[0],r[1])]; del design[None]
    for k,e,p,q,_,_ in sorted(rows,key=lambda r:(r[0],r[1])): print(f'{k} | {e[0]}:{e[1]} | {e[5] or "conversion"} | {p} | {q}')
    n=collections.Counter(r[0] for r in rows)
    print(f'{len(pairs)} pairs, {len(pairs)-n["instance"]-n["types"]} the same, '+', '.join(f'{n[k]} {k}' for k in('instance','types','only 2.13','only 3'))+f'; {len(both)} files, {len(fx^fy)} in one dump only; {sum(OWN.values())} implicits in version-specific files left out'+''.join(f'; {v} by design: {k}' for k,v in design.items()),file=sys.stderr)
if __name__=='__main__': main()
