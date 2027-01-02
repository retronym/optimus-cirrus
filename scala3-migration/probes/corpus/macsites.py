import re,sys,collections
for f in sys.argv[1:]:
    t=open(f,errors='replace').read(); h=collections.Counter()
    for b in re.split(r'(?m)^(?=-- )',t):
        if 'Scala 2 macro cannot be used' not in b: continue
        m=re.search(r'(?m)^\s*\d+ \|(.*)$',b); s=m[1].strip() if m else '?'
        k='logging' if re.search(r'\blog(ger)?\.?\w*\.(info|warn|error|debug|trace)\b|\.(info|warn|error|debug|trace)\(|^(info|warn|error|debug|trace)\(',s) else s[:70]
        h[k]+=1
    print('==',f.split('/')[-1],h.most_common(12))
