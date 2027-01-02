package optimus.records

import optimus.platform.annotations.internal.ClassRecord
import optimus.platform.pickling._
import optimus.platform.storable.StorableCompanionBase
import optimus.platform.versioning.RftShape
import optimus.platform.versioning.runtime.TypeInfoRuntime
import optimus.reflect.currentMirror
import optimus.reflect.universe._

import java.nio.file.{Files, Path, Paths}
import scala.util.Try

/** Prints the record of every class in the directories given, and compares the types in it with those that reflection finds. */
object Main {
  private def classes(dir: Path): List[String] = {
    val files = Files.walk(dir)
    try files.toArray.toList.map(f => dir.relativize(f.asInstanceOf[Path]).toString).filter(_.endsWith(".class"))
        .map(_.stripSuffix(".class").replace('/', '.')).sorted
    finally files.close()
  }

  def main(args: Array[String]): Unit = {
    val loader = getClass.getClassLoader
    // Some classes need a library that is missing here
    val missing = Set.newBuilder[String]
    def load(name: String): Option[(Class[_], List[String])] =
      try {
        val c = Class.forName(name, false, loader)
        Option(c.getDeclaredAnnotation(classOf[ClassRecord])).map(c -> _.value.toList)
      } catch { case _: LinkageError => missing += name; None }
    val recorded = args.toList.flatMap(d => classes(Paths.get(d))).distinct.flatMap(load(_))
    recorded.foreach { case (c, lines) => lines.zipWithIndex.foreach { case (l, i) => println(s"### ${c.getName}.$i = $l") } }

    var members, different, failed = 0
    recorded.foreach { case (c, _) =>
      try {
        val tpe = currentMirror.classSymbol(c).toType
        ClassDesc.of(c).get.members.foreach { m =>
          members += 1
          val declared = TypeDesc.of(tpe.decl(TermName(m.name).encodedName).typeSignature.finalResultType)
          val found = m.tpe.instantiate(Nil)
          if (found != declared) { different += 1; println(s"DIFFERENT ${c.getName}.${m.name}: $declared, recorded as $found") }
        }
      } catch { case e: Throwable => failed += 1; println(s"FAILED ${c.getName}: $e") }
    }
    // What production code asks: the type of the class, those of stored properties, and shapes
    var asked, wrong = 0
    def same(what: String)(expected: => Any)(actual: => Any): Unit = {
      asked += 1
      val (e, a) = (Try(expected).toOption, Try(actual).toOption)
      if (e != a) { wrong += 1; println(s"WRONG $what: $e, not $a") }
    }
    recorded.foreach { case (c, _) =>
      same(s"type of ${c.getName}")(TypeDesc.of(currentMirror.classSymbol(c).toType))(TypeDesc.ofClass(c))
      def show(s: RftShape) = (s.className, s.fields.toList, s.isCanonical)
      same(s"shape of ${c.getName}")(show(TypeInfoRuntime.reflectedShape(c, true)))(show(TypeInfoRuntime.shapeOf(c, true)))
      val infos = Try(Class.forName(c.getName + "$", true, loader).getField("MODULE$").get(null)).toOption.collect { case o: StorableCompanionBase[_] => o.info }
      for (p <- infos.toList.flatMap(_.properties) if p.isStored) {
        same(s"type of ${c.getName}.${p.name}")(TypeDesc.of(p.typeTag.tpe))(p.storedType)
        same(s"record of ${c.getName}.${p.name}")(true)(ClassDesc.storedType(c, p.name).isDefined)
      }
    }
    println(s"ASKED $asked answers: $wrong wrong")
    val chars = recorded.flatMap(_._2).map(_.length).sum
    println(s"CHECKED ${recorded.size} classes, $members members: $different different, $failed failed. $chars characters. ${missing.result().size} classes can't be loaded")

    val again = recorded.map(_._1)
    val start = System.nanoTime
    again.foreach(ClassDesc.read(_))
    println(s"TIME ${(System.nanoTime - start) / 1000 / again.size} us for each record")
  }
}
