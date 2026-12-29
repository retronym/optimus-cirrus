"""What `app` and the code it uses outside the buildtool are made of."""
from common import *
PF=S+'/platform-full'
SUPPORT=['dht/projects/client3','dht/projects/common3','dht/projects/digest','stratosphere/bootstrap','stratosphere/common','stratosphere/common-macros','platform/projects/git-utils','platform/projects/bitbucket-utils','platform/projects/rest-utils','platform/projects/security_akka_http-client']
MODULES={'support':SUPPORT,'app':['buildtool/projects/app','buildtool/projects/rest']}
def files(d): return sorted(os.path.join(p,f) for p,_,x in os.walk(d) for f in x if f.endswith(('.scala','.java')))
def copy(mod,to,v='213'):
    other='scala-3' if v=='213' else 'scala-2.13'
    for d in MODULES[mod]:
        base=f'{R}/optimus/{d}/src/main'
        for f in files(base):
            if f'/main/{other}/' not in f: write(f'{to}/{d.split("/")[-1]}/{os.path.relpath(f,base)}',open(f).read())
    if mod=='support':
        # Missing from the prebuilt outputs of the platform, or incomplete there.
        A='optimus/platform/projects/'; U=A+'platform/src/main/scala/optimus/platform/util/'
        for f in [A+'alarms/src/main/scala/optimus/tools/scalacplugins/entity/SlowCompilationMessage.scala',U+'LoggingHelper.scala',U+'ArgumentPublisher.scala']:
            t=open(f'{R}/{f}').read()
            # Two members the export refers to but doesn't define.
            t=t.replace('PackageAliases.aliasesOldToNew','Map.empty[String, String]').replace('Properties.batchId -> (i + 1) :: versionProperties','versionProperties')
            write(f'{to}/platform/{os.path.basename(f)}',t)
        for f in files(PROTO): write(f'{to}/proto/{os.path.relpath(f,PROTO)}',open(f).read())
        for f in files(H+'/stubs'): write(f'{to}/stubs/{os.path.relpath(f,H+"/stubs")}',open(f).read())
# Used by the platform and the buildtool. The Scala 3 class path of the other probes doesn't have it.
J8=glob.glob(LIBS['213'].split('/org/scala-lang/')[0].split(':')[-1]+'/org/scala-lang/modules/scala-java8-compat_3/1.0.2/*.jar')[:1]
def app_cp(v,mod):
    own=[f'{W}/out213/support'] if mod=='app' else []
    if v=='213': plat=[f'{PF}/out213/{m}' for m in os.listdir(PF+'/out213')]+[PF+'/stubs.out',S+'/priql3/out213']+[O+'/'+m for m in os.listdir(O)]
    else: plat=[f'{PF}/out3/{m}' for m in os.listdir(PF+'/out3')]+[PF+'/stubs.out',PF+'/shared',S+'/priql3/out',S+'/core3/out']+[S+'/core3/deps/'+d for d in os.listdir(S+'/core3/deps')]+[O+'/stubs',O+'/inputs',O+'/entityagent']
    return ':'.join([f'{W}/out{v}/{d}' for d in DEPS]+own+plat+[LIBS[v]]+(J8 if v=='3' else [])+open(JIB).read().split()+open(APPLIBS).read().split())
def PLUGIN213(mod):
    if mod!='app': return []
    p=[O+'/'+m for m in 'entityplugin spray_json utils collections alarms scala_compat annotations stagingplugin core_macro'.split()]+[x for x in LIBS['213'].split(':') if not re.search(r'scala-(library|reflect|compiler)',x)]
    return ['-Xplugin:'+':'.join(p),'-P:entity:enableStaging:true','-P:entity:loom:true']
opens=[a for p in 'exports=java.base/jdk.internal.vm exports=java.base/jdk.internal.misc exports=java.management/sun.management opens=java.base/java.lang opens=java.base/java.util.concurrent opens=java.management/sun.management'.split() for k,m in [p.split('=')] for a in ('--add-'+k,m+'=ALL-UNNAMED')]
AGENT=[f'-javaagent:{W}/agent.jar']+opens+['-Doptimus.loom.transformations=true','-Doptimus.loom.compiler.level=1','-Doptimus.graph.async.profiler=false']
