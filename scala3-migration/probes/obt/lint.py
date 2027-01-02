"""lint.py [module,...]: what probes/lints and -Xsource:3 report about the sources on 2.13, before Scala 3 sees them. Needs the lint plugin built in $OBT_WORK/lint/plugin."""
from common import *
import collections
from concurrent.futures import ThreadPoolExecutor
def run(mod):
    out=f'{W}/lint/{mod}'; os.makedirs(out,exist_ok=True); args=out+'.args'; write(args,'\n'.join(sources(mod,'213')))
    r=subprocess.run(['nice',J+'/java','-Xss16m','-Xmx3g','-cp',LIBS['213'],'scala.tools.nsc.Main','-Yrangepos','-Xsource:3','-Xlint:-missing-interpolator,_','-Wnumeric-widen','-Wconf:any:w','-Xplugin:'+W+'/lint/plugin','-language:_','-Ymacro-annotations','-Xmaxerrs','100000','-Xmaxwarns','100000',IMPORTS,'-classpath',cp('213',mod),'-d',out,'@'+args],capture_output=True,text=True)
    t=r.stdout+r.stderr; write(out+'.log',t); c=collections.Counter(); ex={}
    for m in re.finditer(r'(?m)^(/\S+\.scala:\d+): (warning|error): (.*)',t):
        x=(m[3][:7] if re.match(r'\[204',m[3]) else re.sub(r"\b[\w.$]*[A-Z][\w.\[\]]*|`[^`]*`|'[^']*'",'_',m[3])[:100]); k=(m[2],'fix' if 'quickfixable' in m[3] else '-',x); c[k]+=1; ex.setdefault(k,m[1].split('/')[-1]+' '+m[3][:110])
    return f'== {mod}: exit {r.returncode}\n'+'\n'.join(f'{n:5} {k[0]} {k[1]:3} {k[2]}  @{ex[k]}' for k,n in c.most_common(30))
with ThreadPoolExecutor(3) as p:
    for x in p.map(run,sys.argv[1].split(',') if len(sys.argv)>1 else DEPS): print(x)
