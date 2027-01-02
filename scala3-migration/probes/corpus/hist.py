import re,sys,collections
for f in sys.argv[1:]:
    t=open(f,errors='replace').read()
    h=collections.Counter(); ex={}
    blocks=re.split(r'(?m)^(?=-- )',t)
    for b in blocks:
        m=re.match(r'-- (?:\[(E\d+)\] )?(.*?(?:Error|Migration Warning)): (\S+)',b)
        if not m: continue
        msg=[l.split('|',1)[1].strip() for l in b.splitlines()[1:] if re.match(r'\s*\|',l)]
        msg=[x for x in msg if x and not re.fullmatch(r'\^+',x)]
        k=(m[1] or '-',m[2],re.sub(r"\b[\w.$]*[A-Z]\w*\b|'[^']*'",'_',(msg or [''])[0])[:75])
        h[k]+=1; ex.setdefault(k,(m[3].split('projects/')[-1].split('/')[-1],(msg or [''])[0][:130]))
    print('==',f.split('/')[-1],sum(h.values()))
    for k,n in h.most_common(40): print(f'{n:4} {k[0]} {k[1]} | {ex[k][1]}  @{ex[k][0]}')
