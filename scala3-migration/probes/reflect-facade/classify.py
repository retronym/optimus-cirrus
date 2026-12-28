# classify.py WORKDIR: why the two readers disagree about core's classes. Each differing class gets every cause that applies.
import re, sys, collections
def load(f): return dict(l.rstrip('\n').split(' => ', 1) for l in open(f) if ' => ' in l)
W = sys.argv[1]; a, b = load(W + '/c2.txt'), load(W + '/c3.txt'); k = collections.Counter(); why = collections.defaultdict(list)
def causes(x, y):
    if x.startswith('FAILS'): return ['scala-reflect: no symbol for the companion the compiler adds to a value class' if 'no symbol could be loaded' in x else 'unexplained']
    if y.startswith('FAILS'): return ['facade: class made by the compiler, with no Scala signature' if 'has no Scala signature' in y else 'unexplained']
    out = set(); (p, m), (q, n) = (re.match(r'(.*?>) (.*)', s).groups() for s in (x, y))
    if p != q:
        if 'scala.caps.Pure' in q: out.add('library: Scala 3.9 adds the parent scala.caps.Pure'); q = q.replace('scala.caps.Pure,', '')
        if re.search(r'\.\$\w', p): out.add('scala-reflect: names a Java inner (non-static) class $X')
        if re.sub(r'\.\$(?=\w)', '.', p) != q: out.add('unexplained')
    A, B = (collections.Counter(s for s in l.split('; ') if s) for l in (m, n)); less, more = A - B, B - A
    for d in list(less):
        t = d.split(': ')[0]; same = [e for e in more if e.split(': ')[0] == t]
        if '<refinement>' in d and same: out.add('both: a refinement has no name of its own; scala-reflect puts an owner before <refinement>')
        elif '<repeated>' in d and same: out.add('scala-reflect: reports a varargs parameter field as <repeated>, not Seq')
        elif '.$' in d and same: out.add('scala-reflect: names a Java inner (non-static) class $X')
        elif d.startswith('def ') and '<init>' not in d and not same: out.add('scala-reflect: lists bridge methods'); continue
        else: out.add('unexplained'); continue
        for e in same: del more[e]
    for e in more:
        if '<init>' in e: out.add('scala-reflect: omits the constructors of a Java class that are not public')
        elif e.startswith(('type ', 'val ')): out.add('scala-reflect: names a Java inner (non-static) class $X')
        else: out.add('unexplained')
    return sorted(out)
for c, x in a.items():
    y = b.get(c, 'FAILS missing')
    f = 'same' if x == y else 'both fail' if x.startswith('FAILS') and y.startswith('FAILS') else 'only scala-reflect fails' if x.startswith('FAILS') else 'only the facade fails' if y.startswith('FAILS') else 'differ'
    k[f] += 1
    if x != y: [why[w].append(c) for w in causes(x, y)]
print(dict(k)); [print(f'  {len(v):4} {w}, e.g. {v[0]}') for w, v in sorted(why.items(), key=lambda t: -len(t[1]))]
if '-v' in sys.argv: [print(w, c, sep='\t') for w, v in why.items() for c in v]
