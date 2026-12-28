"""build.py 213|3 [compiler options]: compile examples_platform and talks from the repo's sources, with the stand-in for the reactive module and the runner.
On Scala 3, rows.patch first gives the `new { }` query rows a named type. Set ROWS=1 to use the patch on 2.13 too."""
import sys,shutil
sys.dont_write_bytecode=True; sys.path.insert(0,sys.path[0]+'/../platform-full')
from common import *
v=sys.argv[1]; X=S+'/examples'; HERE=R+'/scala3-migration/probes/examples'; src=f'{X}/src{v}'; out=f'{X}/out{v}'
for d in(src,out): shutil.rmtree(d,ignore_errors=True)
os.makedirs(out)
for m in('examples_platform','talks'): shutil.copytree(f'{PROJECTS}/{m}/src/main',f'{src}/{m}')
for d in('reactive','runner','checks'): shutil.copytree(f'{HERE}/{d}',f'{src}/{d}')
if v=='3' or os.environ.get('ROWS'):
    r=subprocess.run(['patch','-p1','-s','-d',src+'/examples_platform/scala/optimus/examples','-i',HERE+'/rows.patch'],capture_output=True,text=True)
    if r.returncode: sys.exit(r.stdout+r.stderr)
P=':'.join([O+'/'+m for m in 'entityplugin spray_json utils collections alarms scala_compat annotations stagingplugin core_macro'.split()]+[x for x in L2.split(':') if not re.search(r'scala-(library|reflect|compiler)',x)])
cp=W+(f'/out213/platform_profiler:'+cp213('platform_profiler') if v=='213' else f'/out3/platform_profiler:'+cp3('platform_profiler'))
write(f'{X}/args{v}','\n'.join(sources(src))); write(f'{X}/cp{v}',out+':'+cp)
if v=='213': cmd=['-Xmx4g','-cp',L2,'scala.tools.nsc.Main','-nowarn','-language:_','-Ymacro-annotations','-Xmaxerrs','1000',IMPORTS,'-Xplugin:'+P,'-P:entity:enableStaging:true','-P:entity:loom:true']
else: cmd=['-Xmx7g','-cp',L3,'dotty.tools.dotc.Main','-color:never','-nowarn',IMPORTS,f'-Xplugin:{Q}/plug',f'-Xplugin:{W}/plug','-P:entityprobe:optimus','-P:entityprobe:loom','-source:3.0-migration','-language:implicitConversions,higherKinds,existentials,postfixOps','-Xmax-inlines','64']
r=subprocess.run([J+'/java','-Xss16m']+cmd+['-cp' if v=='213' else '-classpath',cp,'-d',out]+sys.argv[2:]+[f'@{X}/args{v}'],capture_output=True,text=True); t=r.stdout+r.stderr
write(f'{X}/log{v}',t)
print(f'{v}: exit {r.returncode}, {len(sources(src))} files, '+str(len(re.findall(r'(?m)^-- .*Error: |: error: ',t)))+' errors')
if r.returncode: print('\n'.join([l for l in t.replace(src+'/','').split('\n') if not l.startswith('checking')][:60])); sys.exit(1)
j=[f for f in sources(src) if f.endswith('.java')]
sys.exit(subprocess.run([J+'/javac','-nowarn','-proc:none','-cp',out+':'+cp+':'+L2,'-d',out]+j).returncode)
