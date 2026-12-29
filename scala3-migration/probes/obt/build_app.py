"""build_app.py [support|app,...]: compile the modules that need libraries or packages the public export lacks, with 2.13.
Works on copies of the sources. Whatever an error is in gets replaced by ??? until there are no errors; $OBT_WORK/MODULE.cuts lists what was cut.
"support" is the code outside the buildtool that `app` uses. Needs build.py 213, and the class path of the extra libraries in $OBT_WORK/applibs2.txt."""
import shutil,collections
from common import *
from app_common import *
CUT=W+'/cut.jar'
if not os.path.exists(CUT): subprocess.run(['scala-cli','--power','package','--offline','--assembly',R+'/scala3-migration/probes/platform-full/Cut.scala','--workspace',W+'/cut','-o',CUT,'-f'],check=True)
def javac(mod,out,c,src):
    fs=[f for f in files(src) if f.endswith('.java')]; n=len(fs)
    while fs:
        r=subprocess.run([J+'/javac','-nowarn','-proc:none','-Xmaxerrs','1000','-cp',out+':'+c,'-d',out]+fs,capture_output=True,text=True)
        bad=set(re.findall(r'(?m)^(/\S+\.java):\d+: error',r.stderr))&set(fs)
        if r.returncode==0: break
        if not bad: print(r.stderr[:800]); return 1
        fs=[f for f in fs if f not in bad]
    if n: print(f'  {mod}: {len(fs)} of {n} Java files')
    return 0
def build(mod):
    src=f'{W}/src213/{mod}'; out=f'{W}/out213/{mod}'; log=f'{W}/{mod}.cuts'
    for d in(src,out): shutil.rmtree(d,ignore_errors=True); os.makedirs(d)
    if os.path.exists(log): os.remove(log)
    copy(mod,src); c=app_cp('213',mod)
    for i in range(40):
        fs=files(src); write(f'{W}/args213.{mod}','\n'.join(fs))
        r=subprocess.run(['nice',J+'/java','-Xss16m','-Xmx6g','-cp',LIBS['213'],'scala.tools.nsc.Main','-nowarn','-language:_','-Ymacro-annotations','-Xmaxerrs','100000',IMPORTS]+PLUGIN213(mod)+['-cp',c,'-d',out,f'@{W}/args213.{mod}'],capture_output=True,text=True)
        t=r.stdout+r.stderr; write(f'{W}/log/213.{mod}.{i}',t)
        es=[(m[1],int(m[2]),m[3],m[4]) for m in re.finditer(r'(?m)^(/\S+?):(\d+): error: (.*(?:\n(?!/| *\^).*)*?)\n( *)\^',t)]
        if not es:
            if r.returncode: print(mod,'2.13: exit',r.returncode,t[-1500:]); return 1
            k=collections.Counter(l.split('\t')[1] for l in open(log)) if os.path.exists(log) else {}
            print(f'{mod} 2.13: exit 0, {len(fs)} files, cut: {dict(k)}',flush=True); return javac(mod,out,c,src)
        cuts=[]
        for f,l,msg,sp in es: ls=open(f).read().split('\n'); cuts.append(f'{f}\t{sum(len(x)+1 for x in ls[:l-1])+len(sp)}\t{msg.splitlines()[0]}')
        print(f'  round {i}: {len(es)} errors',flush=True)
        c2=subprocess.run([J+'/java','-Xss16m','-cp',CUT,'Cut',log],input='\n'.join(cuts),capture_output=True,text=True); print(c2.stdout[:600],end='')
        if c2.returncode: print(c2.stderr[:500]); return 1
    return 1
for m in sys.argv[1].split(',') if len(sys.argv)>1 else ['support','app']:
    if build(m): sys.exit(1)
