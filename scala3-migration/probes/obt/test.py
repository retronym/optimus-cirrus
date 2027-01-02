"""test.py 213|3 [module,...] : compile src/test of the modules, run its JUnit tests, and write what they record to $OBT_WORK/results/VERSION. Needs build.py run first."""
import shutil
from common import *
v=sys.argv[1]; mods=sys.argv[2].split(',') if len(sys.argv)>2 else list(DEPS); res=f'{W}/results/{v}'; fail=0
def out(m): return f'{W}/test{v}/{m}'
for mod in mods:
    d=out(mod); shutil.rmtree(d,ignore_errors=True); os.makedirs(d); src=f'{PROJECTS}/{mod}/src/test'
    fs=[p for p in glob.glob(src+'/**/*.scala',recursive=True) if f'/{"scala-3" if v=="213" else "scala-2.13"}/' not in p]
    path=':'.join([d,out('core'),f'{W}/out{v}/{mod}',cp(v,mod)])
    if v=='213': cmd=['-cp',LIBS[v],'scala.tools.nsc.Main','-nowarn','-language:_']
    else: cmd=['-cp',LIBS[v],'dotty.tools.dotc.Main','-color:never','-nowarn','-source:3.9','-language:implicitConversions,postfixOps']
    r=subprocess.run(['nice',J+'/java','-Xss16m']+cmd+[IMPORTS,'-classpath',path,'-d',d]+fs,capture_output=True,text=True)
    if r.returncode: print(f'{mod} {v}: tests do not compile\n'+(r.stdout+r.stderr)[:4000]); sys.exit(1)
    if os.path.isdir(src+'/resources'): shutil.copytree(src+'/resources',d,dirs_exist_ok=True)
    ts=[os.path.relpath(p,d)[:-6].replace('/','.') for p in glob.glob(d+'/**/*Test.class',recursive=True)]
    r=subprocess.run(['nice',J+'/java','-Dgolden.out='+res,'-Dfile.encoding=UTF-8']+os.environ.get('TEST_JAVA_OPTS','').split()+['-cp',path,'org.junit.runner.JUnitCore']+ts,capture_output=True,text=True); write(f'{W}/log/test{v}.{mod}',r.stdout+r.stderr)
    print(f'{mod} {v}:',*re.findall(r'(?m)^(?:OK .*|Tests run.*|\d+\) .*|org\.junit\.\S*Failure.*|java\.\S+(?:Exception|Error).*)$',r.stdout)[:14],sep='\n  ',flush=True); fail|=r.returncode
sys.exit(fail)
