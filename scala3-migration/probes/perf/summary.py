"""summary.py: mean of the rounds in $S3_WORK/perf/results, each round being one JVM, with the range over rounds. Writes results.json next to this file."""
import json,glob,os,statistics as st
W=os.environ['S3_WORK']+'/perf/results/'; H=os.path.dirname(os.path.abspath(__file__)); V=('states','loom','scala3'); d={}
for f in sorted(glob.glob(W+'*.k*.json')):
    kind,_,v,_,_=os.path.basename(f).split('.')
    for r in json.load(open(f)): d.setdefault((r['benchmark'].split('.')[-1],1 if kind=='seq' else 8),{}).setdefault(v,[]).append(r['primaryMetric']['score'])
out=[]
for (b,t),x in sorted(d.items()):
    m={v:st.mean(x[v]) for v in V}; row={'case':b,'threads':t,**{v:round(m[v],1) for v in V},'loom_vs_states':round(m['loom']/m['states'],2),'scala3_vs_loom':round(m['scala3']/m['loom'],2),'rounds':len(x['loom'])}
    # Range of the ratio when each round is compared with the same round of the other variant.
    for n,a,c in(('loom_range','loom','states'),('scala3_range','scala3','loom')): q=[p/s for p,s in zip(x[a],x[c])]; row[n]=[round(min(q),2),round(max(q),2)]
    out.append(row); print(f'{b:15}{t:2}',*[f'{m[v]:8.1f}' for v in V],f"{row['loom_vs_states']:6.2f} {row['loom_range']}  {row['scala3_vs_loom']:5.2f} {row['scala3_range']}")
json.dump(out,open(H+'/results.json','w'),indent=1)
