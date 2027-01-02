"""Paths, class paths and modules. $S3_WORK holds the outputs of probes/corpus, core3, priql3 and platform-full; $OBT_WORK is where this probe writes."""
import os,re,subprocess,sys,glob
sys.dont_write_bytecode=True
H=os.path.dirname(os.path.abspath(__file__)); S=os.environ['S3_WORK']; W=os.environ['OBT_WORK']
R=subprocess.run(['git','-C',H,'rev-parse','--show-toplevel'],capture_output=True,text=True).stdout.strip(); PROJECTS=R+'/optimus/buildtool/projects'
J=os.path.expanduser('~/.sdkman/candidates/java/21.0.12+1.1-tem/bin'); O=os.environ.get('REF_WORK',S)+'/corpus/out213'
LIBS={v:open(f'{S}/corpus/libs-{"2.13" if v=="213" else 3}.cp').read().strip() for v in('213','3')}
# Every module gets this root import, although the .obt files don't say so: runconf doesn't compile without it.
IMPORTS='-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq'
# In dependency order.
DEPS={'core':[],'format':['core'],'runconf':['core']}
# jib-core and what it needs, one jar per line, without the libraries that are on the class path anyway. Written by libs.py.
JIB=W+'/jiblibs.txt'
APPLIBS=W+'/applibs.txt'; PROTO=W+'/proto'
def platform(v):
    """The modules of optimus/platform that the ones here use."""
    ms='annotations scala_compat collections utils spray_json core_macro breadcrumbs'.split()
    return [f'{O}/{m}' if v=='213' else f'{S}/core3/deps/{m}' for m in ms]+[O+'/stubs']
def cp(v,mod): return ':'.join([f'{W}/out{v}/{d}' for d in DEPS[mod]]+platform(v)+[LIBS[v]]+open(JIB).read().split())
def write(p,t): os.makedirs(os.path.dirname(p),exist_ok=True); open(p,'w').write(t)
def sources(mod,v):
    other='scala-3' if v=='213' else 'scala-2.13'
    return sorted(p for p in glob.glob(f'{PROJECTS}/{mod}/src/main/*/**/*',recursive=True) if p.endswith(('.scala','.java')) and f'/main/{other}/' not in p)
