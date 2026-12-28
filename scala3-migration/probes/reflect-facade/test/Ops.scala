package optimus.t
import optimus.reflect.universe._

/** Operations that the DAL schema code doesn't use, but other Optimus code does. */
object Ops {
  import Dump.s
  def tagOf[T: TypeTag]: Type = typeTag[T].tpe
  def main(a: Array[String]): Unit = {
    def p(k: String)(v: => Any): Unit = println(s"$k = ${s(v)}")
    val mirror = runtimeMirror(getClass.getClassLoader)
    p("typeTag")(List(tagOf[List[m.Money]], tagOf[m.Color.Value]))
    for (n <- List("m.Money", "m.Trade", "java.lang.String", "m.Types.Holder", "m.Missing")) p(s"staticClass $n")(mirror.staticClass(n).fullName)
    for (n <- List("m.Shape", "m.Color", "m.Missing")) p(s"staticModule $n")(mirror.staticModule(n).fullName + " " + mirror.reflectModule(mirror.staticModule(n)).instance.getClass.getName)
    p("baseType List/Seq")(typeOf[List[m.Money]].baseType(typeOf[Seq[Any]].typeSymbol))
    p("baseType IntBox/Box")(typeOf[m.Types.IntBox].baseType(typeOf[m.Types.Box[Any]].typeSymbol))
    p("baseType Sub/Named")(typeOf[m.Sub].baseType(typeOf[m.Named].typeSymbol))
    p("baseType unrelated")(typeOf[m.Money].baseType(typeOf[m.Named].typeSymbol) =:= NoType)
    p("erasure List")(typeOf[List[Int]].erasure)
    p("erasure Money")(typeOf[m.Money].erasure)
    p("erasure Int")(typeOf[Int].erasure)
    p("erasure Array")(typeOf[Array[List[Int]]].erasure)
    p("erasure alias")(typeOf[m.Types.Alias].erasure)
    p("runtimeClass Money")(mirror.runtimeClass(typeOf[m.Money]).getName)
    p("runtimeClass List")(mirror.runtimeClass(typeOf[List[Int]]).getName)
    p("runtimeClass Int")(mirror.runtimeClass(typeOf[Int]).getName)
    p("runtimeClass Array")(mirror.runtimeClass(typeOf[Array[Int]]).getName)
    p("knownDirectSubclasses")(typeOf[m.Shape].typeSymbol.asClass.knownDirectSubclasses.map(_.fullName).toList.sorted)
    val money = new m.Money(1.5, "usd"); val t = typeOf[m.Money]
    p("reflectMethod twice")(mirror.reflect(money).reflectMethod(t.member(TermName("twice")).asMethod)())
    p("reflectField extra")(mirror.reflect(money).reflectField(t.member(TermName("extra")).asTerm).get)
    p("reflectField amount")(mirror.reflect(money).reflectField(t.member(TermName("amount")).asTerm).get)
  }
}
