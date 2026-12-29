"""test_app.py 213|3 [CLASSES]: compile src/test of `app`, run it, and write what it records to $OBT_WORK/results/VERSION. Needs build_app.py for 213, and check_app3.py app for 3; CLASSES overrides the output of those."""
import shutil
from app_common import *
v=sys.argv[1]; app=sys.argv[2] if len(sys.argv)>2 else f'{W}/out{v}/app'; res=f'{W}/results/{v}'; d=f'{W}/test{v}/app'; src=PROJECTS+'/app/src/test'
shutil.rmtree(d,ignore_errors=True); os.makedirs(d)
# The agent and the replacement for a class of args4j that the platform needs come from probes/examples.
AGENT=W+'/agent.jar'; ARGS=W+'/args4j'
path=':'.join([d,ARGS,app,f'{W}/test{v}/core',app_cp(v,'app')]); reflect=next(l for l in LIBS['213'].split(':') if '/scala-reflect-' in l)
if v=='213': cmd=['-cp',LIBS[v],'scala.tools.nsc.Main','-nowarn','-language:_','-Ymacro-annotations']+PLUGIN213('app')
else: cmd=['-cp',LIBS[v],'dotty.tools.dotc.Main','-color:never','-nowarn','-source:3.9','-language:implicitConversions,postfixOps',f'-Xplugin:{W}/plug','-P:entityprobe:optimus','-P:entityprobe:loom']
r=subprocess.run(['nice',J+'/java','-Xss16m']+cmd+[IMPORTS,'-classpath',path+':'+reflect,'-d',d]+files(src),capture_output=True,text=True)
if r.returncode: print(f'app {v}: tests do not compile\n'+(r.stdout+r.stderr)[:4000]); sys.exit(1)
for r in [*glob.glob(PROJECTS+'/*/src/main/resources'),src+'/resources']: shutil.copytree(r,d,dirs_exist_ok=True)
# What a build resolves, from the cache of coursier.
repo=W+'/repo'
if not os.path.isdir(repo):
    c=subprocess.run(['coursier','fetch','--mode','offline','org.scala-lang:scala-compiler:2.13.18','org.scala-lang:scala2-sbt-bridge:2.13.18'],capture_output=True,text=True,check=True).stdout.split()
    def take(f):
        root,a=f.split('/maven2/'); to=f'{repo}/{a}'; os.makedirs(os.path.dirname(to),exist_ok=True); shutil.copy(f,to)
        if f.endswith('.pom'):
            # Resolution reads the parents of a POM and the POMs it imports, too.
            for g,n,ver in re.findall(r'<(?:parent|dependency)>\s*<groupId>([\w.-]+)</groupId>\s*<artifactId>([\w.-]+)</artifactId>\s*<version>([\w.-]+)</version>',open(f).read()):
                p=f'{root}/maven2/{g.replace(".","/")}/{n}/{ver}/{n}-{ver}.pom'
                if os.path.exists(p) and not os.path.exists(p.replace(root+'/maven2',repo)): take(p)
    for j in c: take(j); [take(p) for p in glob.glob(os.path.dirname(j)+'/*.pom')]
# In loom mode a node that waits for another keeps its thread, and the buildtool stalls when it has few.
opens=[a for p in 'exports=java.base/jdk.internal.vm exports=java.base/jdk.internal.misc exports=java.management/sun.management opens=java.base/java.lang opens=java.base/java.util.concurrent opens=java.management/sun.management'.split() for k,m in [p.split('=')] for a in ('--add-'+k,m+'=ALL-UNNAMED')]
r=subprocess.run(['nice',J+'/java','-Xmx2g','-javaagent:'+AGENT]+opens+['-Doptimus.loom.transformations=true','-Doptimus.loom.compiler.level=1','-Doptimus.gthread.ideal=64','-Doptimus.graph.async.profiler=false','-Doptimus.logging.checkAsync=false','-Dfile.encoding=UTF-8','-Dgolden.out='+res,'-Dtest.maven.repo='+repo]+os.environ.get('TEST_JAVA_OPTS','').split()+['-cp',R+'/scala3-migration/probes/examples/resources:'+path,'org.junit.runner.JUnitCore','optimus.buildtool.BuildTest'],capture_output=True,text=True,timeout=300)
write(f'{W}/log/test{v}.app',r.stdout+r.stderr)
print(f'app {v}:',*re.findall(r'(?m)^(?:OK .*|Tests run.*|\d+\) .*|org\.junit\.\S*Failure.*|\S+(?:Exception|Error)\b.*|Caused by.*)$',r.stdout)[:14],sep='\n  '); sys.exit(r.returncode)
