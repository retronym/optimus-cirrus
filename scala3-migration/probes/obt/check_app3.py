"""check_app3.py OUT [compiler options]: compile `app` with Scala 3 from the copies build_app.py made, and count the errors. Needs the entity plugin in $OBT_WORK/plug. SRC overrides the sources, and SOURCE overrides -source."""
import collections,shutil
from app_common import *
name=sys.argv[1]
# coursier has only a 2.13 build. Its signatures mention macro types, so compiling against it needs scala-reflect; running doesn't.
REFLECT=next(l for l in LIBS['213'].split(':') if '/scala-reflect-' in l)
out=f'{W}/out3/{name}'; shutil.rmtree(out,ignore_errors=True); os.makedirs(out)
src=os.environ.get('SRC',W+'/src213/app'); write(f'{W}/args3.{name}','\n'.join(files(src)))
r=subprocess.run(['nice',J+'/java','-Xss16m','-Xmx7g','-cp',LIBS['3'],'dotty.tools.dotc.Main','-color:never','-nowarn',IMPORTS,f'-Xplugin:{W}/plug','-P:entityprobe:optimus','-P:entityprobe:loom','-source:'+os.environ.get('SOURCE','3.9'),'-language:implicitConversions,higherKinds,existentials,postfixOps,reflectiveCalls','-Xmax-inlines','64','-classpath',app_cp('3','app')+':'+REFLECT,'-d',out]+sys.argv[2:]+[f'@{W}/args3.{name}'],capture_output=True,text=True)
t=r.stdout+r.stderr; write(f'{W}/log/3.{name}',t)
es=re.findall(r'(?m)^-- (?:\[(E\d+)\] )?(.*?)Error: (\S+?):(\d+):(\d+) .*\n((?:.*\|.*\n)+)',t)
print(f'app 3: exit {r.returncode}, {len(es)} errors in {len({e[2] for e in es})} files')
def msg(e): return ' '.join(x.split('|',1)[1].strip() for x in e[5].split('\n')[1:] if '|' in x and not re.match(r'\s*\|\s*\^+\s*$',x)).strip()
for (c,k),n in collections.Counter((e[0],e[1].strip()) for e in es).most_common(): print(n,c,k)
for e in es: print(f'{e[2].split("/buildtool/")[-1]}:{e[3]} {e[0]} {msg(e)[:230]}')
if r.returncode and not es: print(t[-1500:])
if r.returncode==0:
    for f in files(src):
        if f.endswith('.java') and subprocess.run([J+'/javac','-nowarn','-proc:none','-cp',out+':'+app_cp('3','app'),'-d',out,f],capture_output=True).returncode: print('left out',f.split('/')[-1])
