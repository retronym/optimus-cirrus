"""Paths and classpaths. $S3_WORK holds the outputs of the other probes, $REF_WORK (or $S3_WORK) those of probes/corpus."""
import os,glob,re,subprocess
H=os.path.dirname(os.path.abspath(__file__)); S=os.environ['S3_WORK']; W=S+'/platform-full'; O=os.environ.get('REF_WORK',S)+'/corpus/out213'
R=subprocess.run(['git','-C',H,'rev-parse','--show-toplevel'],capture_output=True,text=True).stdout.strip(); PROJECTS=R+'/optimus/platform/projects'
J=os.path.expanduser('~/.sdkman/candidates/java/21.0.12+1.1-tem/bin'); Q=S+'/priql3'; C=S+'/core3'
L2=open(S+'/corpus/libs-2.13.cp').read().strip(); L3=open(S+'/corpus/libs-3.cp').read().strip()
TQ=glob.glob(os.path.expanduser('~/Library/Caches/Coursier/v1/https/repo1.maven.org/maven2/ch/epfl/scala/tasty-query_3/1.9.0/*.jar'))[0]
E='dal_environment'; CO=['dal_core',E]; V=['versioning_runtime']+CO; CL=['dal_client']+V; PD=['priql_dal_persistence']+CL
DEPS={'dal_environment':[],'dal_core':[E],'versioning_runtime':CO,'priql_dal_persistence':CO,'dal_client':V,'priql_dal':PD,'platform':['priql_dal']+PD,'platform_profiler':['platform','priql_dal']+PD}
BEFORE_PRIQL=(E,'dal_core','versioning_runtime','dal_client')
# These modules also need the client of the SilverKing store, which is Java.
SILVERKING=('dal_core','dal_client','platform')
SK=[R+'/'+f for f in subprocess.run(['git','-C',R,'ls-files','optimus/silverking/projects/silverking/src/main/java','optimus/silverking/projects/silverking_utils/src/main/java'],capture_output=True,text=True).stdout.split() if f.endswith('.java')]
IMPORTS='-Yimports:java.lang,scala,scala.Predef,optimus.scala212.DefaultSeq'
def cp213(mod): return ':'.join([W+'/out213/'+d for d in DEPS[mod]]+[W+'/stubs.out']+([] if mod in BEFORE_PRIQL else [Q+'/out213'])+[O+'/'+m for m in os.listdir(O)]+[L2])
def cp3(mod): return ':'.join([W+'/out3/'+d for d in DEPS[mod]]+[W+'/stubs.out',W+'/shared']+([] if mod in BEFORE_PRIQL else [Q+'/out'])+[C+'/out']+[C+'/deps/'+d for d in os.listdir(C+'/deps')]+[O+'/stubs',O+'/inputs',O+'/entityagent',TQ,L3,os.environ.get('J8','')])
def write(p,t): os.makedirs(os.path.dirname(p),exist_ok=True); open(p,'w').write(t)
def sources(d): return [os.path.join(p,f) for p,_,x in os.walk(d) for f in x if f.endswith(('.scala','.java'))]
def javac(v,mod):
    """The module's own Java files, without those that need a missing library."""
    out=f'{W}/out{v}/{mod}'; fs=[f for f in sources(f'{W}/src{v}/{mod}') if f.endswith('.java')]; n=len(fs)
    while fs:
        r=subprocess.run([J+'/javac','-nowarn','-proc:none','-Xmaxerrs','1000','-implicit:none','-sourcepath',R+'/optimus/silverking/projects/silverking/src/main/java','-cp',out+':'+(cp213(mod) if v=='213' else cp3(mod)+':'+L2),'-d',out]+fs,capture_output=True,text=True)
        bad=set(re.findall(r'(?m)^(/\S+\.java):\d+: error',r.stderr))&set(fs)
        if r.returncode==0: break
        if not bad: print(r.stderr[:600]); return 1
        fs=[f for f in fs if f not in bad]
    if n: print(f'  {mod}: {len(fs)} of {n} Java files',flush=True)
    return 0
