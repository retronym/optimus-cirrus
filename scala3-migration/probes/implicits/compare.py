"""compare.py <dump of 2.13> <dump of Scala 3>: pairs what each compiler resolved, by file and position, and prints what differs, tab separated:
kind, file:line, name, 2.13, Scala 3. An event is paired by its exact end first, then by line and name, for text that one build has shifted.
  instance   another implicit
  types      the same implicit with other type arguments
  method     another member: declared elsewhere, or with another name
  overload   another overload of the same member
  order      a for comprehension with x = e: 2.13 computes every x first, -source:3.9 runs the body for each
  widening   a number is converted by one compiler only, or to another type
  only 2.13, only 3   the other compiler has nothing there
compare.py --group <result>...: counts the results that have the same pattern, over all files, and gives one place for each."""
import sys,re,collections
def place(p):
    """The path below the source folder, and whether that folder is for one compiler only."""
    m=re.match(r'.*?/(scala|scala-2\.13|scala-3|java)/(.*)','/'+p)
    return (m[2],'-' in m[1]) if m else (p.split('/')[-1],False)
OWN=collections.Counter()   # in files that only one compiler sees
def tidy(s):
    s=re.sub(r'\bscala\.reflect\.api\.(\w+\.)?(\w+?)(Api)?\b(?=[.,)(]|$)',r'optimus.reflect.universe.\2',s); s=re.sub(r'\b(Runtime|Java)Mirror\b','Mirror',s); s=re.sub(r'[\w.$]*\$anon(\$\d+)?\b','$anon',s); s=re.sub(r'(?<=\w)\(\)$','',s)
    s=s.replace('$hash','#'); s=re.sub(r'\bsuper[\w$]+\$\$(?=\w)','',s); s=re.sub(r'evidence\$\d+','evidence',s)
    s=re.sub(r'\bjava\.lang\.(String|Object)\b',r'\1',s); s=re.sub(r'\bscala\.Predef\.(Map|Set)\b',r'scala.collection.immutable.\1',s); s=re.sub(r'\bscala\.Predef\.String\b','String',s); s=re.sub(r'\bscala\.runtime\.TypeBox\.CAP\b|(?<![\w.])_\$\d+','_',s); s=s.replace('scala.AnyRef','Object')
    s=re.sub(r'[\w.]+\.evidence\b','evidence',s); s=re.sub(r'[\w.]*TypeTag\.materialize','typetag',s)
    return s.replace('.package.','.').replace('`','')
def read(f):
    out=[]
    for l in open(f):
        p,line,a,b,kind,name,ident,full,*owners=l.rstrip('\n').split('\t')
        p,own=place(p)
        if own: OWN[f]+=1; continue
        param='parameter' if owners and owners[0].endswith(' param') else 'super' if name.startswith('super') and '$$' in name else ''
        out.append((p,int(line),int(a),int(b),kind,tidy(name),tidy(ident),tidy(full),param,tidy(owners[0].removesuffix(' param')) if owners else ''))
    return out
def pair(x,y):
    pairs=[]
    for step,key in enumerate((lambda e:(e[0],e[2],e[3],e[4],e[5]),lambda e:(e[0],e[1],e[4],e[5],e[6]),lambda e:(e[0],e[1],e[4],e[5]),lambda e:(e[0],e[2],e[3],e[4]),lambda e:(e[0],e[1],e[4]))):
        d=collections.defaultdict(list)
        for e in y: d[key(e)].append(e)
        use=lambda e: d.get(key(e)) if step<1 or e[4]!='lit' and (step<4 or e[4]!='call') else None
        # among candidates at one place, first those that agree
        for same in(lambda e,c:c[7]==e[7],lambda e,c:c[6]==e[6],lambda e,c:True):
            rest=[]
            for e in x:
                m=next((c for c in use(e) or () if same(e,c)),None)
                if m: d[key(e)].remove(m); pairs.append((e,m))
                else: rest.append(e)
            x=rest
        y=[e for q in d.values() for e in q]
    return pairs,x,y
def one_member(e,f):
    """The same member with two parents that declare it, where each compiler names another one."""
    a,b=(g[9].partition('(') for g in(e,f))
    return e[5]==f[5] and (e[9]==f[9] or len(e[7])>len(e[6]) and a[2]==b[2] and bool({*a[0].split()}&{*b[0].split()}))
def near(x,y):
    """Pairs what is left by its value and the nearest line: for text that one build has shifted by some lines."""
    pairs=[]
    for full in(7,6):
        d=collections.defaultdict(list); rest=[]
        for c in y: d[c[0],c[4],c[5],c[full]].append(c)
        for e in x:
            q=[c for c in d[e[0],e[4],e[5],e[full]] if abs(c[1]-e[1])<=80]
            if q: m=min(q,key=lambda c:abs(c[1]-e[1])); d[e[0],e[4],e[5],e[full]].remove(m); pairs.append((e,m))
            else: rest.append(e)
        x=rest; y=[c for q in d.values() for c in q]
    return pairs,x,y
def expected(k,e,f,other,folded,matched):
    """Differences by design, counted apart."""
    if e[4]=='call':
        if k=='only 3' and any(a<e[3]<=b for a,b in folded.get(e[0],())): return 'a constant that 2.13 computes in typer'
        if e[6]=='scala.StringContext.apply': return 'string interpolation'
        both=e[6]+' '+other
        if k=='method' and f and f[8] and e[5]==f[5]: return {'parameter':'a constructor parameter that a parent class has too','super':'super.x in a trait'}[f[8]]
        if k=='method' and e[5]==f[5] and e[6].startswith('scala.collection.WithFilter.') or k=='only 2.13' and e[5]=='withFilter': return 'a filter for a pattern in a for comprehension that always matches'
        if k=='only 3' and e[6] in('scala.collection.IterableFactory.apply','scala.List'): return 'List(), which 2.13 replaces with Nil'
        if re.match(r'scala\.runtime\.Abstract(Partial)?Function|scala\.annotation\.Annotation\.new',e[6]): return 'a parent class that 2.13 adds'
        if re.search(r'\bscala\.reflect\.|optimus\.reflect',both): return 'the reflection API, which optimus.reflect provides on Scala 3'
        if re.fullmatch(r'scala\.Tuple\d+\.apply',both.strip()): return 'a tuple'
        if k=='only 2.13' and 'silverking' in (e[0]+e[6]).lower(): return 'in code that uses SilverKing, whose library is missing here: not compared'
        if e[5]=='new $anon': return 'an anonymous class'
        if e[6] in('scala.Predef.classOf','scala.compiletime.package$package.uninitialized','scala.Any.$asInstanceOf$','scala.Predef.assert'): return 'classOf, assert, uninitialized or a cast, which only one compiler writes as a call'
        if e[6].startswith('scala.xml.'): return 'an XML literal'
        if e[6].startswith('java.lang.invoke.'): return 'a method handle, whose signature depends on the call'
        if k=='only 2.13' and re.fullmatch(r'scala\.Tuple\d+\.unapply',e[6]): return 'val (a, b) = ..., which Scala 3 writes without a pattern'
        if e[6]=='Object.new Object': return 'a parent class without arguments'
        if k.startswith('only') and (e[0],e[1],e[7]) in matched: return 'a copy of a call on the same line, from desugaring'
        return
    if k=='only 2.13' and e[5]=='orNull': return 'orNull takes no implicit in the library of Scala 3.9'
    if e[5] in('newArray','newGenericArray'): return 'new Array[T], which each compiler writes in its own way'
    if k=='only 3' and e[4]=='arg' and 'tag' not in e[6] and re.fullmatch(r'\w+(; \w+)*',e[6]): return 'a constructor or a generated method passes on its own implicit parameters'
LOOP={'map','flatMap','foreach','withFilter'}
def differing(a,b):
    """The part of two texts that differs."""
    x,y=(re.findall(r'[\w.$]+|\W',s) for s in(a,b)); i=0
    while i<min(len(x),len(y)) and x[i]==y[i]: i+=1
    j=0
    while j<min(len(x),len(y))-i and x[-1-j]==y[-1-j]: j+=1
    return ''.join(x[i:len(x)-j]).strip(' ,'),''.join(y[i:len(y)-j]).strip(' ,')
def group(files):
    n=collections.Counter(); first={}
    for f in files:
        for l in open(f):
            k,at,name,a,b=l.rstrip('\n').split('\t')
            if k=='types': name,(a,b)='',differing(a,b)
            g=(k,name,a,b); n[g]+=1; first.setdefault(g,f.split('/')[-1].removesuffix('.diff')+' '+at)
    for g,c in sorted(n.items(),key=lambda x:(x[0][0],-x[1],x[0])): print(c,*g,first[g],sep=' | ')
def main():
    x,y=read(sys.argv[1]),read(sys.argv[2]); fx={e[0] for e in x}; fy={e[0] for e in y}; both=fx&fy
    folded=collections.defaultdict(list)
    for e in x:
        if e[4]=='lit': folded[e[0]].append((e[2],e[3]))
    pairs,a,b=pair([e for e in x if e[0] in both],[e for e in y if e[0] in both])
    lit=lambda e:e[4]=='lit'
    a=[e for e in a if not lit(e)]; b=[e for e in b if not lit(e)]   # only a literal that both have says anything
    more,a,b=near(a,b); pairs+=more; rows=[]; same=0
    for e,f in pairs:
        if e[4]=='call' and (e[6].endswith('.'+f[6]) or one_member(e,f)): same+=1; continue   # or a local class
        if e[6]!=f[6]: rows.append(({'call':'method','num':'widening','lit':'widening'}.get(e[4],'instance'),e,e[6],f[6],f))
        elif e[7]!=f[7]: rows.append(('overload' if e[4]=='call' else 'types',e,e[7],f[7],f))
    bound=collections.defaultdict(list)
    for e in a:
        if e[4]=='bind': bound[e[0]].append(e[1])
    rows+=[('widening' if e[4]=='num' else 'order' if e[4]=='bind' else 'only 2.13',e,e[6],'') for e in a]+[('widening' if e[4]=='num' else 'only 3',e,'',e[6]) for e in b]
    matched={(e[0],e[1],e[7]) for e,f in pairs if e[4]=='call' and e[7]==f[7]}; design=collections.Counter(); rest=[]
    for r in rows:
        d=expected(r[0],r[1],r[4] if len(r)>4 else None,r[2]+' '+r[3],folded,matched) or r[1][4]=='call' and (r[1][5] in LOOP or '.Tuple' in r[2]+r[3]) and any(0<=r[1][1]-l<=40 for l in bound[r[1][0]]) and 'the calls that a for comprehension with x = e is written as' or None
        if d: design[d]+=1
        else: rest.append(r)
    for k,e,p,q,*_ in sorted(rest,key=lambda r:(r[0],r[1])): print(k,f'{e[0]}:{e[1]}',e[5] or('for' if k=='order' else 'conversion'),p,q,sep='\t')
    for title,kinds in('implicits',('arg','conv')),('members',('call','bind')),('numbers',('num','lit')):
        ps=sum(e[4] in kinds for e,_ in pairs); n=collections.Counter(r[0] for r in rest if r[1][4] in kinds)
        print(f'{title}: {ps} pairs, {ps-sum(n[k] for k in("instance","types","method","overload"))-sum(1 for e,f in pairs if e[4] in kinds and e[4] in("num","lit") and e[6]!=f[6])} the same'+''.join(f', {v} {k}' for k,v in sorted(n.items())),end='; ',file=sys.stderr)
    print(f'{len(both)} files, {len(fx^fy)} in one dump only; {sum(OWN.values())} events in version-specific files left out'+''.join(f'; {v} by design: {k}' for k,v in design.items()),file=sys.stderr)
if __name__=='__main__': group(sys.argv[2:]) if sys.argv[1]=='--group' else main()
