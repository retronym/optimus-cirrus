"""load_app.py 213|3 [CLASSES]: load the classes of `app` with the agent, to find methods that it can't transform and classes that it breaks."""
from app_common import *
v=sys.argv[1]; app=sys.argv[2] if len(sys.argv)>2 else f'{W}/out{v}/app'; reflect=next(l for l in LIBS['213'].split(':') if '/scala-reflect-' in l)
r=subprocess.run(['nice',J+'/java','-XX:-OmitStackTraceInFastThrow']+AGENT+['-cp',':'.join([app,W+'/args4j',app_cp(v,'app'),reflect]),H+'/LoadAll.java',app],capture_output=True,text=True)
t=r.stdout+r.stderr; write(f'{W}/log/load{v}.app',t); bad=t.count('at optimus.graph.loom.compiler.LCompiler.transform(')
print(f'app {v}: {bad} methods not transformed'); print(*[l for l in r.stdout.split('\n') if re.search(r'^[\w.$]+: \S*Error|classes loaded',l)],sep='\n'); sys.exit(bool(bad or r.returncode))
