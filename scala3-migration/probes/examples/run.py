"""run.py 213|3 [name ...]: runs the apps in apps.txt, each in its own JVM, and leaves what they print in $S3_WORK/examples/run<version>."""
import sys,shutil,concurrent.futures as cf
sys.dont_write_bytecode=True; sys.path.insert(0,sys.path[0]+'/../platform-full')
from common import *
v=sys.argv[1]; X=S+'/examples'; HERE=R+'/scala3-migration/probes/examples'; D=f'{X}/run{v}'; os.makedirs(D,exist_ok=True)
A=X+'/agent.jar'
def build_agent():
    L=R+'/optimus/platform/projects/entityagent/src/main/java/optimus/graph/loom'; src=[f'{d}/{f}' for d,_,fs in os.walk(L) for f in fs if f.endswith('.java')]
    if os.path.exists(A) and all(os.path.getmtime(f)<os.path.getmtime(A) for f in src): return
    write(X+'/m.mf','Premain-Class: optimus.EntityAgent\nCan-Redefine-Classes: true\nCan-Retransform-Classes: true\n')
    shutil.copytree(O+'/entityagent',X+'/agent',dirs_exist_ok=True)
    subprocess.run([J+'/javac','-nowarn','-XDsuppressNotes','-proc:none','-XDignore.symbol.file']+[a for p in ('misc','vm') for a in ('--add-exports',f'java.base/jdk.internal.{p}=ALL-UNNAMED')]+['-cp',X+'/agent:'+open(f'{X}/cp213').read(),'-d',X+'/agent']+src,check=True)
    subprocess.run([J+'/jar','cfm',A,X+'/m.mf','-C',X+'/agent','.'],check=True)
build_agent()
OPENS=[a for p in 'exports=java.base/jdk.internal.vm exports=java.base/jdk.internal.misc exports=java.management/sun.management opens=java.base/java.lang opens=java.base/java.util.concurrent opens=java.management/sun.management'.split() for k,m in [p.split('=')] for a in ('--add-'+k,m+'=ALL-UNNAMED')]
def run(app):
    name,args,how=(app.split('|')+[''])[:3]; name=name.strip(); args=args.split(); props=[a for a in args if a.startswith('-D')]; args=[a for a in args if not a.startswith('-D')]
    cmd=[J+'/java','-XX:+UseSerialGC','-Xmx1g',f'-javaagent:{A}']+OPENS+['-Doptimus.loom.transformations=true','-Doptimus.loom.compiler.level=1','-Doptimus.graph.async.profiler=false','-Duser.name=tester','-Duser.timezone=UTC']+props+['-cp',HERE+'/resources:'+X+'/agent:'+open(f'{X}/cp{v}').read(),'optimus.examplesrun.Run']+args
    try: r=subprocess.run(cmd,stdout=subprocess.PIPE,stderr=subprocess.STDOUT,text=True,timeout=100,cwd=D); t,c=r.stdout,r.returncode
    except subprocess.TimeoutExpired as e: t,c=(e.stdout or b'').decode(),'timeout'
    write(f'{D}/{name}.raw',t)
    lines=t.split('\n')
    if 'sort' in how: lines.sort()
    write(f'{D}/{name}.txt','\n'.join(lines)+f'\nexit {c}\n'); return name,c,len(lines)
apps=[l.strip() for l in open(HERE+'/apps.txt') if l.strip() and l[0]!='#']; want=sys.argv[2:]
with cf.ThreadPoolExecutor(6) as ex:
    for n,c,l in ex.map(run,[a for a in apps if not want or a.split('|')[0].strip() in want]): print(f'{n}: exit {c}, {l} lines')
