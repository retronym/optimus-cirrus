# variants.py <class dir>: per NodeQ case, which overloads of Lambda1.create and Lambda2.create its code calls, and whether a constant is a node
import re,subprocess,sys,collections
out=subprocess.run(['javap','-p','-c','-cp',sys.argv[1],'user.NodeQ$'],capture_output=True,text=True).stdout
cur=None; r=collections.defaultdict(list)
cases=re.findall(r'^  public .* (\w+)\(\);',out,re.M)
for l in out.split('\n'):
    m=re.match(r'^  \S.* ([\w$]+)\(',l)
    if m: cur=next((p for p in m[1].split('$') if p in cases),'(unattributed)')
    m=re.search(r'(Lambda[12])\$?\.create:\(L[\w/]*?/(\w+);',l) or re.search(r'(AsyncValueHolder)\$?\.constant\$(NF):',l)
    if m: r[cur].append(m[1]+':'+m[2])
for c in cases+['(unattributed)']:
    if c in r: print(c, ' '.join(sorted(r[c])))
