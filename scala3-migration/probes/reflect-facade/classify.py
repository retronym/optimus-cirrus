# classify.py WORKDIR: why the two readers disagree about core's classes.
import sys, collections
def load(f): return dict(l.rstrip('\n').split(' => ', 1) for l in open(f) if ' => ' in l)
a, b = load(sys.argv[1] + '/c2.txt'), load(sys.argv[1] + '/c3.txt'); k = collections.Counter(); why = collections.Counter()
for n, x in a.items():
    y = b.get(n, 'FAILS missing')
    f = x.startswith('FAILS'), y.startswith('FAILS')
    if any(f): k[{(1, 1): 'both fail', (1, 0): 'only scala-reflect fails', (0, 1): 'only the facade fails'}[tuple(map(int, f))]] += 1
    elif x == y: k['same'] += 1
    else:
        k['differ'] += 1
        A, B = (collections.Counter(s.split('> ', 1)[-1].split('; ')) for s in (x, y))
        if x.split('> ')[0] != y.split('> ')[0]: why['name, flags or parents'] += 1
        for side, d in (('only in scala-reflect', A - B), ('only in facade', B - A)):
            for m in d: why[side + ': ' + ('constructor' if '<init>' in m else m.split(' ')[0] + (' with type <none>' if '<none>' in m else ''))] += 1
print(dict(k)); [print(' ', c, w) for w, c in why.most_common(12)]
