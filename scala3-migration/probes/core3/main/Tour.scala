package optimus.tour

import optimus.examples.platform.entities.SimpleCalcs
import optimus.platform._
import optimus.platform.AdvancedUtils
import optimus.platform.pickling.PropertyMapOutputStream
import optimus.platform.relational.tree.{MethodPosition, TypeInfo, typeInfo}
import scprobe.Api._

/** Parts of core that depend on ported macros, async collections or runtime reflection. Every line is compared between compilers. */
object Tour {
  def show(what: String)(f: => Any): Unit = println(s"$what = ${try f catch { case t: Throwable => t }}")
  class Pair[A, B](val a: A, val b: B)
  trait Named { def name: String }
  def info(t: TypeInfo[_]): String = s"${t.name} ${t.classes.map(_.getName)} ${t.typeParams.map(info)} ${t.primaryConstructorParams} ${t.propertyNames.sorted}"
  def where(implicit p: MethodPosition): MethodPosition = p

  def main(args: Array[String]): Unit = {
    EvaluationContext.initializeWithoutRuntime()
    val sc = SimpleCalcs("n", 7, 1)
    val xs = (1 to 200).toVector

    show("apar.map")(xs.apar.map(i => sc.b(i.toDouble)).sum)
    show("apar.filter")(xs.apar.filter(i => sc.b(i.toDouble) > 2900))
    show("apar.withFilter")((for (i <- xs.apar if sc.b(i.toDouble) > 2950) yield i).toString)
    show("apar.flatMap")(xs.take(4).apar.flatMap(i => List(sc.b(i.toDouble), i.toDouble)))
    show("apar.collect")(xs.apar.collect { case i if sc.b(i.toDouble) > 2970 => sc.b(i.toDouble) })
    show("apar.collectFirst")(xs.apar.collectFirst { case i if sc.b(i.toDouble) > 100 => i })
    show("apar.collectFirst, none")(xs.apar.collectFirst { case i if i > 1000 => i })
    show("option.collect")(Option(3).apar.collect { case 3 => sc.a })
    show("aseq.foldLeft")(xs.aseq.foldLeft(0.0)((acc, i) => acc + sc.b(i.toDouble)))
    show("set.apar.map")(Set(1, 2, 3).apar.map(i => i * sc.x).toList.sorted)

    show("getOrRecover, no failure")(NodeTry(sc.a).getOrRecover { case _: IllegalArgumentException => -1 })
    show("getOrRecover")(NodeTry[Int](throw new IllegalArgumentException("x")).getOrRecover { case b: IllegalArgumentException => b.getMessage.length + sc.a })
    show("getOrRecover, guard fails")(NodeTry[Int](throw new IllegalArgumentException("x")).getOrRecover { case b: IllegalArgumentException if b.getMessage == "y" => 1 })
    show("getOrRecover, other type")(NodeTry[Int](throw new IllegalArgumentException("x")).getOrRecover { case _: ArrayIndexOutOfBoundsException => 1 })
    show("recover")(NodeTry[Int](throw new IllegalArgumentException("x")).recover { case _: IllegalArgumentException => sc.x }.get)
    show("recover, throws again")(NodeTry[Int](throw new IllegalArgumentException("x")).recover { case _: IllegalArgumentException => throw new IllegalArgumentException("z") }.get)
    show("recoverWith")(NodeTry[Int](throw new IllegalArgumentException("x")).recoverWith { case _: IllegalArgumentException => NodeTry(sc.x + 1) }.get)

    show("asNode.apply2")(asNode.apply2((a: Int, b: Int) => a + b + sc.x).apply(1, 2))
    show("timed")({ val r = AdvancedUtils.timed(sc.a); (r._1 >= 0, r._2) })
    // the column and offset differ: Scala 3 places an implicit argument after the call, 2.13 at its start
    show("position, line")(where.toString.replaceAll(".*[/-](Tour.scala),(line-\\d+).*", "$1 $2"))

    show("TypeInfo Int")(info(typeInfo[Int]))
    show("TypeInfo String")(info(typeInfo[String]))
    show("TypeInfo List[Int]")(info(typeInfo[List[Int]]))
    show("TypeInfo Map")(info(typeInfo[Map[String, List[Double]]]))
    show("TypeInfo Pair")(info(typeInfo[Pair[Int, String]]))
    show("TypeInfo intersection")(info(typeInfo[Pair[Int, String] with Named]))
    show("TypeInfo refinement")(info(typeInfo[Named { def size: Int }]))
    show("TypeInfo entity")(info(typeInfo[SimpleCalcs]))
    show("property type")(SimpleCalcs.info.properties.map(p => (p.name, p.propertyClass)).sortBy(_._1))
    show("property type tag")(SimpleCalcs.info.properties.map(p => (p.name, p.typeInfo.toString)).sortBy(_._1))

    show("pickle")({
      val out = new PropertyMapOutputStream
      out.writeStartArray(); out.writeInt(1); out.writeDouble(2.5); out.writeRawObject("s"); out.writeEndArray(); out.value
    })
    show("reflection: members")({
      val m = optimus.core.utils.RuntimeMirror.forClass(classOf[Pair[_, _]])
      m.classSymbol(classOf[Pair[_, _]]).toType.members.filter(s => s.isPublic && s.owner.fullName.startsWith("optimus.tour")).map(_.name.toString.trim).toList.distinct.sorted
    })
    show("reflection: companion")(optimus.platform.util.ReflectUtils.getCompanion[Any](classOf[SimpleCalcs]) == SimpleCalcs)
    System.exit(0)
  }
}
