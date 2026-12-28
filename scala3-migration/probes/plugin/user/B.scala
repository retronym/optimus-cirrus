package b
import a._
import opt._
import opt.Api._

@entityA class Sub(k: Int) extends Base(k) with MixTop {
  @nodeA override def abs(i: Int): String = "abs" + i           // covariant: needs a bridge
  @nodeA override def conc(i: Int): Int = super.conc(i) + 1000
  @nodeA override val toVal: Int = 2
  def superQ = asNode(super.conc(1))
  def protClosure = List(1).map(i => asNode(prot(i)))           // protected, other package, inside a closure
  def liftProt = lift(prot(2))
}

object Main {
  def show(n: String, x: Any) = println(n + ": " + x)
  def main(args: Array[String]): Unit = {
    val f = new Foo(41)
    val e: Entity = f
    show("entity", e.entityInfo + " " + Foo.info)
    val p0: PropertyInfo0[Foo, List[Int]] = Foo.baz
    val p1: PropertyInfo1[Foo, Int, Int] = Foo.bar
    val p2: PropertyInfo2[Foo, Int, String, String] = Foo.two
    show("infos", (p0.f(f), p1.f(f)(1), p2.f(f)(2, "z"), Foo.curried.f(f)(3, 4), Foo.noParens.f(f), Foo.byName.f(f)(3), Foo.varargs.f(f)(List(1, 2)), Foo.dflt.f(f)(1, 2)))
    show("inner info", Foo.inner.name)
    show("params", (asNode(f.bar(1)), asNode(f.two(2, "ab")), asNode(f.curried(2)(3)), asNode(f.noParens()), asNode(f.byName(4)), asNode(f.varargs(1, 2, 3)), f.viaThis))
    show("inferred type", asNode(f.baz).v.head + 1)
    show("defaults", (asNode(f.dflt()), asNode(f.dflt(j = 1)), asNode(f.dflt(j = 1, i = 2))))
    val o = new Over
    show("overloads", (asNode(o.f(1)), asNode(o.f("s")), asNode(o.f(List(1))), asNode(o.f(List("q")))))
    val g = new Gen(1, "b")
    show("generic", (asNode(g.pair).v._2.length, asNode(g.poly("t", 2)), asNode(g.ctx(List(1, 9, 3)))))
    show("generic infos", (Gen.pair.f(new Gen[Any, AnyRef]("x", "y")), Gen.poly.name))
    val s = new Sub(10); val b: Base = s; val m: Mix = s
    show("virtual", (asNode(b.abs(1)), asNode(b.conc(1)), asNode(m.conc(1)), asNode(b.v), asNode(b.toVal), s.superQ))
    show("access", (s.usePriv, s.closPriv, b.In.p(b), Base.peek(b), s.protClosure, s.liftProt))
    show("trait super", (asNode(m.stacked(1)), s.superNode(1)))
    show("own companion", (Base.hand, Base.info, Base.conc.f(b)(1)))
    show("nested", (new Outer.Nested("abc").entityInfo, Outer.Nested.len.f(Outer.Nested("abcd")), asNode(Outer.Nested("ab").len)))
    val d = new Outer.Deep; show("nested in class", (d.Leaf.one.f(new d.Leaf), asNode((new d.Leaf).one)))
    show("apply", (Args(1).show, Args(1, "z").show, Args(s = "n", i = 3).show, asNode(Tys(3, 5).mx)))
    show("case class", (Case(4), asNode(Case(4).twice), Case.twice.f(Case(5)), Case.info))
    show("refined", asNode((new Refl { type T = Int; @nodeA def make = 3 }: Refl).make))
    @entityA class Local(val q: Int) { @nodeA def r = q }
    show("local", (asNode(new Local(6).r), Local.r.f(Local(8))))
    show("inline", Inl.plain(f))
    show("lifted", (lift(f.bar(1)), liftF(3)(i => f.bar(i)), liftF("q")(_.length)))
  }
}

/** Receivers whose static type is not the class that declares the node. */
class Receivers[T <: Base](t: T) {
  def bounded = t.conc(1)
  def sub(s: Sub) = s.toVal + s.v
  def mixed(m: Mix with Entity) = m.conc(2)
  def viaTrait(m: MixTop) = m.stacked(1)
  def inferred(b: Boolean, s: Sub) = (if (b) s else s: Base).conc(3)
}
