"""One line for each program: number | what is wrong | what 2.13 says | what Scala 3 says."""
import sys,re,glob
W=sys.argv[1]
def logs(v): return dict((c.split('\n',1)[0].strip(),c.split('\n',1)[1]) for f in glob.glob(f'{W}/{v}.*.log') for c in re.split(r'(?m)^@@ ',open(f).read())[1:])
def short(s): return re.sub(r'\s+',' ',s).strip()[:110]
a,b=logs('213'),logs('3')
for n in sorted(a):
    title=open(f'{W}/src/{n}.scala').readline()[3:].strip(); num,what=title.split(' ',1)
    es=re.findall(r'(?m)^(?:\S+\.scala:\d+: )?error: (.*)$',a[n]); ids=re.findall(r'Optimus: \((\d+)\)',a[n])
    two='crash' if 'CRASH' in a[n] else 'reported' if num in ids else '-' if not es else short('other: '+es[0])
    m=re.search(r'(?m)^-- .*Error:.*\n(?:.*\|.*\n)*?\s*\|\s*[\^-]+\s*\n\s*\|\s*(.*)$',b[n]); e3='rror:' in b[n] or 'rror]' in b[n]
    three='crash' if 'CRASH' in b[n] or 'Exception in thread' in b[n] else short(m[1]) if m else 'error' if e3 else '-'
    if re.search(rf'Optimus: \({num}\)',b[n]): three='reported'
    print(num,'|',what,'|',two,'|',three)
