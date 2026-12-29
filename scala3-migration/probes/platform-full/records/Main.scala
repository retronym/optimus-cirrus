package optimus.records

import optimus.platform.annotations.internal.ClassRecord
import optimus.platform.pickling._
import optimus.reflect.currentMirror
import optimus.reflect.universe._

import java.nio.file.{Files, Path, Paths}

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
    val chars = recorded.flatMap(_._2).map(_.length).sum
    println(s"CHECKED ${recorded.size} classes, $members members: $different different, $failed failed. $chars characters. ${missing.result().size} classes can't be loaded")

    val again = recorded.map(_._1)
    val start = System.nanoTime
    again.foreach(ClassDesc.of(_))
    println(s"TIME ${(System.nanoTime - start) / 1000 / again.size} us for each record")
  }
}
