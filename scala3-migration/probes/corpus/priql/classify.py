import re,sys,collections
t=open(sys.argv[1],errors='replace').read(); C=collections.Counter(); rest=[]
isM={}
def mfile(p):
    if p not in isM:
        s=open(p,errors='replace').read(); isM[p]=bool(re.search(r'scala\.reflect\.(macros|runtime|api|internal)|scala\.tools\.|universe\._|reify\b',s))
    return isM[p]
for b in re.split(r'(?m)^(?=-- )',t):
    m=re.match(r'-- (?:\[(E\d+)\] )?(.*?Error): (\S+?):(\d+):(\d+)',b)
    if not m: continue
    if mfile(m[3]): k='in macro/reflection file'
    elif 'Scala 2 macro cannot' in b: k='call to a Scala 2 macro'
    else: k='other'; rest.append(b)
    C[k]+=1
print(C); open(sys.argv[1]+'.rest','w').write(''.join(rest))
