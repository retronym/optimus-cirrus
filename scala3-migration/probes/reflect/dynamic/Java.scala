package d
import com.fasterxml.jackson.databind._
import com.fasterxml.jackson.databind.json.JsonMapper
import com.fasterxml.jackson.module.scala._
import java.lang.reflect.Modifier
import scala.util.Try
// The operations that Optimus call sites use without scala-reflect.
object JavaOps {
  def show(k: String)(v: => Any): Unit = println(k + " = " + Try(v).fold(e => { val c = Option(e.getCause).getOrElse(e); "FAILS " + c.getClass.getSimpleName + ": " + String.valueOf(c.getMessage).linesIterator.next().take(230) }, String.valueOf))
  // spray_json ProductFormats.extractFieldNames
  def sprayFields(c: Class[_]): String = {
    val copy = c.getMethods.filter(_.getName.startsWith("copy$default$")).sortBy(_.getName.drop("copy$default$".length).takeWhile(_ != '(').toInt)
    val fields = c.getDeclaredFields.filterNot(f => (f.getModifiers & (Modifier.TRANSIENT | Modifier.STATIC | 0x1000)) > 0)
    if (copy.length != fields.length) sys.error("declares additional fields")
    if (fields.zip(copy).exists { case (f, m) => f.getType != m.getReturnType }) sys.error("Cannot determine field order")
    fields.map(_.getName).mkString(",")
  }
  def module(c: Class[_]): Any = c.getField("MODULE$").get(null)
  def main(a: Array[String]): Unit = {
    for (c <- List[Class[_]](classOf[Leaf], classOf[Opts], classOf[Dflt], classOf[LazyC], classOf[LazyOnly], classOf[TwoCtors], classOf[Op], classOf[Poly[_]]))
      show("spray fields " + c.getSimpleName)(sprayFields(c))
    for (c <- List[Class[_]](classOf[Opts], classOf[Poly[_]]))
      show("generic signatures " + c.getSimpleName)(c.getConstructors.head.getGenericParameterTypes.mkString(", "))
    show("constructors TwoCtors")(classOf[TwoCtors].getConstructors.map(_.getParameterTypes.map(_.getSimpleName).mkString("(", ",", ")")).sorted.mkString)
    show("parameter names")(classOf[Leaf].getConstructors.head.getParameters.map(_.getName).mkString(","))
    show("module instance from value")(module(Day.Mon.getClass))
    show("nested objects of Day, class file order")(Class.forName("d.Day$").getDeclaredClasses.map(_.getSimpleName).mkString(","))
    show("module static getter Day.Tue")(module(Class.forName("d.Day$Tue$")))
    show("object in a class has a static instance")(module(Class.forName("d.Holder$Obj$")))
    show("object in a trait has a static instance")(module(Class.forName("d.Inner$E$")))
    show("Enumeration values")(Color.values.toList)
    show("Enumeration withName")(Color.withName("bleu"))
    val m = JsonMapper.builder().addModule(DefaultScalaModule).build()
    show("jackson write Opts")(m.writeValueAsString(Opts(Some(1), Some(2L), None, Seq(3L), Map("k" -> 4))))
    show("jackson read Opts")(m.readValue("""{"i":1,"l":2,"s":"z","xs":[3],"m":{"k":4}}""", classOf[Opts]))
    show("jackson read Opts, use Long in Option")(m.readValue("""{"i":1,"l":2,"s":"z","xs":[3],"m":{"k":4}}""", classOf[Opts]).l.map(_ + 1L))
    show("jackson read Opts, use Long in Seq")(m.readValue("""{"i":1,"l":2,"s":"z","xs":[3],"m":{"k":4}}""", classOf[Opts]).xs.sum)
    show("jackson read Dflt, defaults")(m.readValue("""{"a":1}""", classOf[Dflt]))
    show("jackson write LazyC")(m.writeValueAsString(LazyC(1)))
    show("jackson read TwoCtors")(m.readValue("""{"a":1,"b":"x"}""", classOf[TwoCtors]))
    show("jackson write Op")(m.writeValueAsString(Op(1, "t")))
    show("jackson read Op")(m.readValue(m.writeValueAsString(Op(1, "t")), classOf[Op]))
    show("jackson write HasEnum")(m.writeValueAsString(HasEnum(Color.Blue, 1)))
    show("jackson read Enumeration")(m.readValue("""{"c":{"enumClass":"d.Color","value":"bleu"},"d":1}""", classOf[HasEnum]))
    show("jackson write Enumeration value alone")(m.writeValueAsString(Color.Blue))
    show("jackson write case object")(m.writeValueAsString(Day.Mon))
  }
}
