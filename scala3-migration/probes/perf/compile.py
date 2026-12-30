"""compile.py <rounds>: times each compiler on the `app` and `rest` modules of the buildtool (51,000 lines), from cold and with the same sources, heap and class path scope.
Needs the outputs of probes/obt (on its branch) in $OBT_WORK, and $OBT_PROBES pointing at that folder. Prints wall and CPU seconds."""
import sys,os,time,shutil,resource,statistics as st
sys.dont_write_bytecode=True; sys.path.insert(0,os.environ['OBT_PROBES'])
from app_common import *
REFLECT=next(l for l in LIBS['213'].split(':') if '/scala-reflect-' in l); fs=[f for f in files(W+'/src213/app')]; args=W+'/args.perf'; write(args,'\n'.join(fs))
two=['-cp',LIBS['213'],'scala.tools.nsc.Main','-nowarn','-language:_','-Ymacro-annotations',IMPORTS]
# There is no state machine variant: this module only compiles in loom mode.
C={'loom':two+PLUGIN213('app')+['-cp',app_cp('213','app')],
   'scala3':['-cp',LIBS['3'],'dotty.tools.dotc.Main','-color:never','-nowarn',IMPORTS,f'-Xplugin:{W}/plug','-P:entityprobe:optimus','-P:entityprobe:loom','-source:3.9','-language:implicitConversions,higherKinds,existentials,postfixOps,reflectiveCalls','-Xmax-inlines','64','-classpath',app_cp('3','app')+':'+REFLECT]}
T={v:[] for v in C}
for r in range(int(sys.argv[1])+1):
    for v,c in C.items():
        d=W+'/out.perf'; shutil.rmtree(d,ignore_errors=True); os.makedirs(d); a=resource.getrusage(resource.RUSAGE_CHILDREN); t=time.time()
        x=subprocess.run([J+'/java','-Xss16m','-Xms6g','-Xmx6g']+c+['-d',d,'@'+args],capture_output=True,text=True); w=time.time()-t; b=resource.getrusage(resource.RUSAGE_CHILDREN)
        if x.returncode: sys.exit(v+(x.stdout+x.stderr)[-1500:])
        n=[os.path.getsize(p+'/'+f) for p,_,q in os.walk(d) for f in q if f.endswith('.class')]
        # The first round fills the file cache.
        if r: T[v].append((w,b.ru_utime+b.ru_stime-a.ru_utime-a.ru_stime))
        print(r,v,f'{w:.1f}s wall, {b.ru_utime+b.ru_stime-a.ru_utime-a.ru_stime:.1f}s CPU, {len(n)} class files, {sum(n)} bytes',flush=True)
for v,x in T.items(): print('mean',v,*[f'{st.mean(y):.1f} ({min(y):.1f}-{max(y):.1f})' for y in zip(*x)])
