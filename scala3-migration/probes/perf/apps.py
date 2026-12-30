"""apps.py <rounds> <name,...>: wall and CPU seconds of whole example programs, each in a new JVM, one at a time, with 2.13 and Scala 3 in turn. Both in loom mode. Needs probes/examples to have run."""
import sys,os,re,time,resource,subprocess,statistics as st
S=os.environ['S3_WORK']; H=os.path.dirname(os.path.abspath(__file__)); n=int(sys.argv[1]); want=sys.argv[2].split(',')
src=open(H+'/../examples/run.py').read().split('build_agent()\nOPENS=')[1]; X=S+'/examples'; J=os.path.expanduser('~/.sdkman/candidates/java/21.0.12+1.1-tem/bin')
exec('OPENS='+src.split('\n')[0]); T={}
for r in range(n+1):
    for l in open(H+'/../examples/apps.txt'):
        name,args=[x.strip() for x in (l+'|').split('|')[:2]]
        if name not in want: continue
        a=args.split(); props=[x for x in a if x.startswith('-D')]; a=[x for x in a if not x.startswith('-D')]
        for v in('213','3'):
            D=f'{X}/perf{v}'; os.makedirs(D,exist_ok=True); u=resource.getrusage(resource.RUSAGE_CHILDREN); t=time.time()
            x=subprocess.run([J+'/java','-XX:+UseSerialGC','-Xmx1g',f'-javaagent:{X}/agent.jar']+OPENS+['-Doptimus.loom.transformations=true','-Doptimus.loom.compiler.level=1','-Doptimus.graph.async.profiler=false','-Duser.name=tester','-Duser.timezone=UTC']+props+['-cp',f'{H}/../examples/resources:{X}/agent:'+open(f'{X}/cp{v}').read(),'optimus.examplesrun.Run']+a,capture_output=True,cwd=D)
            w=time.time()-t; e=resource.getrusage(resource.RUSAGE_CHILDREN)
            if r: T.setdefault(name,{}).setdefault(v,[]).append((w,e.ru_utime+e.ru_stime-u.ru_utime-u.ru_stime,x.returncode))
for name,d in T.items():
    m={v:[st.mean(y) for y in zip(*x)] for v,x in d.items()}
    print(f'{name:22}'+' '.join(f'{v}: {m[v][0]:.2f}s wall {m[v][1]:.2f}s CPU exit {m[v][2]:.0f} ({min(y[0] for y in d[v]):.2f}-{max(y[0] for y in d[v]):.2f})' for v in d),f'ratio {m["3"][0]/m["213"][0]:.2f} {m["3"][1]/m["213"][1]:.2f}',flush=True)
