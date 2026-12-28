"""Writes each program and the arguments of both compilers to $CHECKS. Prints the compiler classpaths for run.sh."""
import sys
sys.path.insert(0,sys.argv[1]+"/../platform-full")
from common import *
import shlex
w=os.environ['CHECKS']
for i,c in enumerate(re.split(r'(?m)^//// ',open(sys.argv[1]+"/cases.txt").read())[1:]):
    title,code=c.split('\n',1); only=os.environ.get('ONLY')
    if not only or title.startswith(tuple(only.split())): open(f'{w}/src/c{i:03d}.scala','w').write(f'// {title}\npackage checks\nimport optimus.platform._; import optimus.platform.annotations._\n'+code)
P2=':'.join([O+'/'+m for m in 'entityplugin spray_json utils collections alarms scala_compat annotations stagingplugin core_macro'.split()]+[x for x in L2.split(':') if not re.search(r'scala-(library|reflect|compiler)',x)])
args=lambda n,a: open(f'{w}/{n}','w').write('\n'.join(a))
args('a213',['-language:_','-Ymacro-annotations',IMPORTS,'-Xplugin:'+P2,'-P:entity:enableStaging:true','-P:entity:loom:true','-cp',W+'/out213/platform_profiler:'+cp213('platform_profiler')])
args('a3',['-color:never',IMPORTS,f'-Xplugin:{Q}/plug','-P:entityprobe:optimus','-P:entityprobe:loom','-source:3.0-migration','-language:implicitConversions,higherKinds,existentials,postfixOps','-classpath',W+'/out3/platform_profiler:'+cp3('platform_profiler')])
print('L2='+shlex.quote(L2)); print('L3='+shlex.quote(L3))
