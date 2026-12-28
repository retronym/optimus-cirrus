"""compare.py <expected>: which values survive each of the four ways between a 2.13 build (2) and a Scala 3 build (3).
Columns: 2.13 to itself, Scala 3 to itself, 2.13 to Scala 3, Scala 3 to 2.13, and the last two again while ignoring the serialVersionUID."""
import sys
load=lambda f:{l[4:].split(' = ',1)[0]:l.rstrip('\n').split(' = ',1)[1] for l in open(f) if ' = ' in l}
w={v:load(f'w{v}.txt') for v in '23'}; r={k:load(f'r{k}.txt') for k in('22','23','32','33')}; r.update({'n'+k:load(f'n{k}.txt') for k in('23','32')}); out=[]; good=0
for n in w['2']:
    row=[]
    for k in('22','33','23','32','n23','n32'):
        a,b=w[k[-2]].get(n,'-'),r[k].get(n,'-')
        row.append('ok' if a==b and not a.startswith('FAILS') else 'not written' if a.startswith('FAILS') else b if b.startswith('FAILS') else 'differs: '+b)
    good+=row[:4]==['ok']*4; out.append(f'{n} | '+(' | '.join(row) if len(set(row))>1 else row[0])+('' if w['2'][n]==w['3'].get(n) else f' | written: {w["2"][n][:120]} / {w["3"].get(n,"-")[:120]}'))
open('result.txt','w').write('\n'.join(out)+'\n'); import os
exp=open(sys.argv[1]).read() if os.path.exists(sys.argv[1]) else ''
print(f'{good} of {len(out)} values can be read by both builds, whichever wrote them')
if exp!=open('result.txt').read(): import difflib; print('\n'.join(difflib.unified_diff(exp.split('\n'),open('result.txt').read().split('\n'),'expected','now',lineterm='',n=0))); sys.exit(1)
print('as expected')
