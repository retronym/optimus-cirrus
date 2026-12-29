"""build.py 213|3 [module,...] [compiler options]: compile the modules from the repo's own sources. SOURCE overrides the -source option of Scala 3."""
import shutil
from common import *
v=sys.argv[1]; mods=[a for a in sys.argv[2:3] if not a.startswith('-')]; extra=sys.argv[2+len(mods):]; mods=mods[0].split(',') if mods else list(DEPS)
if not os.path.isdir(STUBS):
    os.makedirs(STUBS); r=subprocess.run([J+'/javac','-nowarn','-d',STUBS]+glob.glob(H+'/stubs/**/*.java',recursive=True)); r.returncode and sys.exit(1)
for mod in mods:
    out=f'{W}/out{v}/{mod}'; shutil.rmtree(out,ignore_errors=True); os.makedirs(out); fs=sources(mod,v); write(f'{W}/args{v}.{mod}','\n'.join(fs))
    if v=='213': cmd=['-Xmx3g','-cp',LIBS[v],'scala.tools.nsc.Main','-nowarn','-language:_','-Ymacro-annotations','-Xmaxerrs','100000']
    else: cmd=['-Xmx3g','-cp',LIBS[v],'dotty.tools.dotc.Main','-color:never','-nowarn','-source:'+os.environ.get('SOURCE','3.9'),'-language:implicitConversions,higherKinds,existentials,postfixOps,reflectiveCalls','-Xmax-inlines','64']
    r=subprocess.run(['nice',J+'/java','-Xss16m']+cmd+[IMPORTS,'-classpath',cp(v,mod),'-d',out]+extra+[f'@{W}/args{v}.{mod}'],capture_output=True,text=True); t=r.stdout+r.stderr
    write(f'{W}/log/{v}.{mod}',t); n=len(re.findall(r'(?m)^-- .*Error: |: error: ',t))
    print(f'{mod} {v}: exit {r.returncode}, {len(fs)} files, {n} errors',flush=True)
    if r.returncode:
        if not n: print(t[-2000:])
        sys.exit(1)
    for d in glob.glob(f'{PROJECTS}/{mod}/src/main/resources'): shutil.copytree(d,out,dirs_exist_ok=True)
