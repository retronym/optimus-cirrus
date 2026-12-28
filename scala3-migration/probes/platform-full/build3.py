"""build3.py [dotc options]: compile the modules with Scala 3, from the shared sources that build213.py cut and those in scala-3/.
scala-3.patch holds what depends on the reflection library, and one class that the public export lacks."""
import sys,shutil
from concurrent.futures import ThreadPoolExecutor
from common import *
for d in('src3','out3'): shutil.rmtree(f'{W}/{d}',ignore_errors=True)
shutil.copytree(W+'/src213',W+'/src3',ignore=shutil.ignore_patterns('scala-2.13'))
for mod in DEPS:
    if os.path.isdir(f'{PROJECTS}/{mod}/src/main/scala-3'): shutil.copytree(f'{PROJECTS}/{mod}/src/main/scala-3',f'{W}/src3/{mod}/scala-3')
for f in sources(W+'/src3'):
    t=open(f).read(); n=t.replace('scala.reflect.runtime','optimus.reflect').replace('versionResolver.result\n','versionResolver.get\n')
    if n!=t: open(f,'w').write(n)
r=subprocess.run(['patch','-p1','-s','-F3','-d',W+'/src3','-i',H+'/scala-3.patch'],capture_output=True,text=True)
if r.returncode: sys.exit(r.stdout+r.stderr)
# dotc resolves the imports of all Java sources, so the ones of missing libraries have to go
sk=[]
for f in SK: g=W+'/src3.silverking/'+os.path.relpath(f,R); write(g,open(f).read()); sk.append(g)
def dotc(mod,fs,out,cp,plugin,extra):
    os.makedirs(out,exist_ok=True); write(f'{W}/args3.{mod}','\n'.join(fs))
    r=subprocess.run([J+'/java','-Xss16m','-Xmx7g','-cp',L3,'dotty.tools.dotc.Main','-color:never','-nowarn',IMPORTS]+([f'-Xplugin:{Q}/plug','-P:entityprobe:optimus','-P:entityprobe:loom'] if plugin else [])+['-source:3.0-migration','-language:implicitConversions,higherKinds,existentials,postfixOps,reflectiveCalls','-Xmax-inlines','64','-classpath',cp,'-d',out]+extra+[f'@{W}/args3.{mod}'],capture_output=True,text=True)
    write(f'{W}/log/3.{mod}',r.stdout+r.stderr); return r.returncode,r.stdout+r.stderr
def build(mod):
    fs=sources(f'{W}/src3/{mod}')+(sk if mod in SILVERKING else []); left_out=set()
    for i in range(12):
        rc,t=dotc(mod,[f for f in fs if f not in left_out],f'{W}/out3/{mod}',cp3(mod),mod not in('dal_core',E),sys.argv[1:])
        es=re.findall(r'(?m)^-- (.*?Error): (\S+?):(\d+):(\d+) .*\n((?:.*\|.*\n)+)',t); java=[e for e in es if e[1].endswith('.java')]
        imports=[e for e in java if re.search(r'\|\s*import ',e[4])]
        for e in imports: x=open(e[1]).read().split('\n'); x[int(e[2])-1]=''; open(e[1],'w').write('\n'.join(x))
        if imports: continue
        if not java: break
        left_out|={e[1] for e in java}
    print(f'{mod} Scala 3: exit {rc}, {len(es)} errors'+(f', without {len(left_out)} Java files' if left_out else ''),flush=True)
    for e in es[:10]: print('  '+e[1].split('/')[-1]+':'+e[2],' '.join(x.split('|',1)[1].strip() for x in e[4].split('\n') if '|' in x)[:300])
    if rc and not es: print(t[-2500:])
    return rc or javac('3',mod)
P3=R+'/scala3-migration/probes'
# 2.13 has the reifier in core, below dal_client. The Scala 3 one still uses a class in priql.
if dotc('shared',[P3+'/simplecalcs/scala3/PropertyInfoTypes.scala',PROJECTS+'/priql/src/main/scala-3/optimus/platform/relational/LambdaReifier.scala'],W+'/shared',cp3('priql_dal'),False,[])[0]: sys.exit(open(W+'/log/3.shared').read()[-3000:])
with ThreadPoolExecutor() as pool:
    for step in([E],['dal_core'],['versioning_runtime'],['priql_dal_persistence','dal_client'],['priql_dal'],['platform'],['platform_profiler']):
        if any(list(pool.map(build,step))): sys.exit(1)
