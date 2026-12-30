"""run.py [module...]: dump the implicits that each compiler inserted, for the modules below core, core, priql, the DAL, platform and profiler modules and the examples.
Scala 3's come from the TASTy files of the existing builds; 2.13 types the same sources again with the dump plugin.
Needs the outputs of probes/corpus, core3, priql3, platform-full and examples. With $OBT_WORK and $OBT_PROBE (probes/obt of the buildtool's branch), also the buildtool.
Writes MODULE.2 and MODULE.3 to $S3_WORK/implicits/out; compare.py compares them. $REUSE=1 keeps the 2.13 dumps."""
import sys,shutil
from concurrent.futures import ThreadPoolExecutor
sys.dont_write_bytecode=True; HERE=sys.path[0]; sys.path.insert(0,HERE+'/../platform-full')
from common import *
X=S+'/implicits'; OUT=X+'/out'; CORPUS=os.path.dirname(O); os.makedirs(OUT,exist_ok=True)
BELOW='alarms annotations scala_compat spray_json core_macro collections stagingplugin utils breadcrumbs core_config debugger gsf_breadcrumbs instrumentation'.split()
LIB=[x for x in L2.split(':') if not re.search(r'scala-(library|reflect|compiler)',x)]
STAGING=['-Xplugin:'+':'.join([O+'/'+m for m in 'stagingplugin alarms scala_compat annotations spray_json'.split()]+LIB)]
ENTITY=['-Xplugin:'+':'.join([O+'/'+m for m in 'entityplugin spray_json utils collections alarms scala_compat annotations stagingplugin core_macro'.split()]+LIB),'-P:entity:enableStaging:true','-P:entity:loom:true']
def others(m): return ':'.join([f'{O}/{d}' for d in os.listdir(O) if d!=m]+[L2])
JOBS={}   # module: source list, 2.13 class path, 2.13 options, Scala 3 output
for m in BELOW+['core']:
    early=m in BELOW[:5]
    JOBS[m]=(f'{CORPUS}/{m}.srcs',others(m),([] if early else [IMPORTS])+([] if early or m=='stagingplugin' else STAGING),C+'/out' if m=='core' else f'{C}/deps/{m}')
JOBS['priql']=(Q+'/srcs213',others(''),[IMPORTS]+ENTITY,Q+'/out')
for m in DEPS: JOBS[m]=(f'{W}/args213.{m}',cp213(m),[IMPORTS]+([] if m in('dal_core',E) else ENTITY),f'{W}/out3/{m}')
JOBS['examples']=(S+'/examples/args213',W+'/out213/platform_profiler:'+cp213('platform_profiler'),[IMPORTS]+ENTITY,S+'/examples/out3')
CP3=':'.join([S+'/examples/out3']+[f'{W}/out3/{m}' for m in DEPS]+[W+'/stubs.out',W+'/shared',Q+'/out',C+'/out']+[C+'/deps/'+d for d in os.listdir(C+'/deps')]+[O+'/stubs',O+'/inputs',O+'/entityagent',TQ,L3,os.environ.get('J8','')])
if os.environ.get('OBT_PROBE'):
    B=os.environ['OBT_WORK']; get=lambda e: subprocess.run([sys.executable,'-c','import sys; sys.path.insert(0,sys.argv[1]); from app_common import *; print('+e+')',os.environ['OBT_PROBE']],capture_output=True,text=True,check=True).stdout.strip()
    for m in('core','format','runconf'): JOBS['obt-'+m]=(f'{B}/args213.{m}',get(f'cp("213","{m}")'),[IMPORTS],f'{B}/out3/{m}')
    JOBS['obt-app']=(f'{B}/args213.app',get('app_cp("213","app")'),[IMPORTS]+ENTITY,f'{B}/out3/app'); CP3+=':'+get('app_cp("3","app")')
def java(*a): return subprocess.run([J+'/java',*a],capture_output=True,text=True)
def build():
    for d in('plugin','main'): shutil.rmtree(f'{X}/{d}',ignore_errors=True); os.makedirs(f'{X}/{d}')
    shutil.copy(HERE+'/plugin/scalac-plugin.xml',X+'/plugin')
    a=java('-cp',L2,'scala.tools.nsc.Main','-usejavacp','-nowarn','-d',X+'/plugin',HERE+'/plugin/ImplicitDump.scala')
    b=java('-Xss8m','-cp',L3,'dotty.tools.dotc.Main','-color:never','-nowarn','-classpath',L3+':'+TQ,'-d',X+'/main',HERE+'/main/TastyImplicits.scala')
    if a.returncode or b.returncode: sys.exit(a.stdout+a.stderr+b.stdout+b.stderr)
def silverking():
    # The TASTy reader needs the classes that the DAL modules refer to; the builds only had the sources.
    d=X+'/silverking'
    if not os.path.isdir(d): os.makedirs(d); write(X+'/sk',"\n".join(SK)); subprocess.run([J+'/javac','-nowarn','-proc:none','-Xmaxerrs','10000','-cp',W+'/out213/dal_core:'+cp213('dal_core'),'-d',d,'@'+X+'/sk'],capture_output=True)
    return d
def dump2(m):
    srcs,cp,opts,_=JOBS[m]
    if os.environ.get('REUSE') and os.path.exists(f'{OUT}/{m}.2'): return True
    r=java('-Xss16m','-Xmx5g','-cp',L2,'scala.tools.nsc.Main','-nowarn','-language:_','-Ymacro-annotations','-Yrangepos',f'-Xplugin:{X}/plugin',f'-P:implicitdump:{OUT}/{m}.2','-Ystop-after:implicitdump',*opts,'-cp',cp,'-d',X+'/plugin',f'@{srcs}')
    n=len(re.findall(': error: |^error: ',r.stdout+r.stderr)); write(f'{X}/log/{m}',r.stdout+r.stderr); print(f'{m} 2.13: exit {r.returncode}, {n} errors',flush=True); return not r.returncode
def dump3(ms):
    r=java('-Xss64m','-Xmx8g','-cp',f'{X}/main:{TQ}:{L3}','TastyImplicits',CP3+':'+silverking(),*[f'{OUT}/{m}.3={JOBS[m][3]}' for m in ms]); print(r.stdout+r.stderr[:3000],flush=True); return not r.returncode
if __name__=='__main__':
    ms=sys.argv[1:] or list(JOBS); build()
    with ThreadPoolExecutor(3) as pool: a=pool.submit(dump3,ms); ok=list(pool.map(dump2,ms)); sys.exit(not(a.result() and all(ok)))
