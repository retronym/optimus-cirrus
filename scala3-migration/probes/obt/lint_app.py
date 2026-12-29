"""lint_app.py: what probes/lints and -Xsource:3 report about `app` on 2.13. Needs build_app.py, and the lint plugin in $OBT_WORK/lint/plugin."""
import collections
from app_common import *
out=W+'/lint/app'; os.makedirs(out,exist_ok=True)
r=subprocess.run(['nice',J+'/java','-Xss16m','-Xmx6g','-cp',LIBS['213'],'scala.tools.nsc.Main','-Yrangepos','-Xsource:3','-Xlint:-missing-interpolator,_','-Wnumeric-widen','-Wconf:any:w','-Xplugin:'+W+'/lint/plugin','-language:_','-Ymacro-annotations','-Xmaxerrs','100000','-Xmaxwarns','100000',IMPORTS]+PLUGIN213('app')+['-classpath',app_cp('213','app'),'-d',out,f'@{W}/args213.app'],capture_output=True,text=True)
t=r.stdout+r.stderr; write(out+'.log',t); c=collections.Counter(); ex={}
for m in re.finditer(r'(?m)^(/\S+\.scala:\d+): (warning|error): (.*)',t):
    x=(m[3][:7] if re.match(r'\[204',m[3]) else re.sub(r"\b[\w.$]*[A-Z][\w.\[\]]*|`[^`]*`|'[^']*'",'_',m[3])[:100]); k=(m[2],'fix' if 'quickfixable' in m[3] else '-',x); c[k]+=1; ex.setdefault(k,m[1].split('/')[-1]+' '+m[3][:110])
print('exit',r.returncode); print('\n'.join(f'{n:5} {k[0]} {k[1]:3} {k[2]}  @{ex[k]}' for k,n in c.most_common()))
