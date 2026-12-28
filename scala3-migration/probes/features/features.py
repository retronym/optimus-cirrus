import subprocess,os,concurrent.futures as cf,json
S=os.environ['S3_WORK']; J=os.path.expanduser('~/.sdkman/candidates/java/21.0.12+1.1-tem/bin/java')
cp2=open(S+'/corpus/libs-2.13.cp').read().strip(); cp3=open(S+'/corpus/libs-3.cp').read().strip()
F={
'wildcard ? (List[?])':'object T { def f(x: List[?]) = x }',
'import a.*':'import scala.collection.mutable.*\nobject T { val x = ListBuffer(1) }',
'import a.{b as c}':'import scala.collection.mutable.{ListBuffer as LB}\nobject T { val x = LB(1) }',
'varargs splice xs*':'object T { def f(x: Int*) = x; val xs = List(1); f(xs*) }',
'intersection A & B':'trait A; trait B; object T { def f(x: A & B): A = x }',
'call site f(using x)':'object T { def f(implicit x: Int) = x; f(using 1) }',
'def f(using x: T)':'object T { def f(using x: Int) = x }',
'given instance':'object T { given Ordering[String] = ??? }',
'creator application (no new)':'class A(x: Int); object T { val a = A(1) }',
'open class':'open class A',
'infix def':'class A { infix def op(x: Int) = x }',
'backticked `given` method':'object T { def `given`(x: Int) = x; `given`(1) }',
'extension methods':'object T { extension (x: Int) def twice = x * 2 }',
'opaque type':'object T { opaque type Id = Long }',
'enum':'enum Color { case Red, Green }',
'export clause':'class A { def x = 1 }; class B(a: A) { export a.x }',
'top-level def':'def f = 1',
'trait parameters':'trait A(x: Int)',
'union type A | B':'object T { def f(x: Int | String) = x }',
'type lambda [X] =>> F':'object T { type F = [X] =>> List[X] }',
'context function A ?=> B':'object T { def f(x: Int ?=> Int) = 1 }',
'inline def':'object T { inline def f(x: Int) = x }',
'match type':'object T { type E[X] = X match { case String => Char } }',
'derives':'case class A(x: Int) derives CanEqual',
'if/then syntax':'object T { val x = if 1 > 0 then 1 else 2 }',
'indentation syntax':'object T:\n  val x = 1',
'polymorphic function type':'object T { val f: [A] => A => A = [A] => (a: A) => a }',
'by-name thunk () => x':'object T { def f(x: => Int) = () => x }',
'by-name eta x _':'object T { def f(x: => Int) = x _ }',
'lambda (x: T) => in braces':'object T { List(1).map { (x: Int) => x } }',
}
def run(cmd): p=subprocess.run(cmd,capture_output=True,text=True); return p.returncode==0,(p.stdout+p.stderr)
def one(kv):
    i,(k,src)=kv; d=f'{S}/feat/{i}'; os.makedirs(d+'/o',exist_ok=True); f=d+'/T.scala'; open(f,'w').write(src)
    b=[J,'-XX:TieredStopAtLevel=1','-Xmx512m']
    a=run(b+['-cp',cp2,'scala.tools.nsc.Main','-usejavacp','-Ystop-after:refchecks','-d',d+'/o',f])[0]
    x=run(b+['-cp',cp2,'scala.tools.nsc.Main','-usejavacp','-Xsource:3-cross','-Ystop-after:refchecks','-d',d+'/o',f])[0]
    t,o=run(b+['-cp',cp3,'dotty.tools.dotc.Main','-usejavacp','-Ystop-after:pickler','-d',d+'/o',f])
    return dict(feature=k,s213=a,s213x=x,s3=t)
with cf.ThreadPoolExecutor(5) as e: R=list(e.map(one,enumerate(F.items())))
json.dump(R,open(S+'/feat/r.json','w'))
for r in R: print(f"{r['feature']:32} 2.13={'Y' if r['s213'] else '-'} Xsource3x={'Y' if r['s213x'] else '-'} 3={'Y' if r['s3'] else '-'}")
