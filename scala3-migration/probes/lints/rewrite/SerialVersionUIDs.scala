package optimus.tools

import java.io.ObjectStreamClass
import java.nio.file.{Files, Paths}

/**
 * Pins the version that 2.13 computes today, so data already serialized stays readable and Scala 3 agrees.
 * Arguments: the file written by -P:s3lint:serial. The compiled 2.13 classes must be on the classpath.
 */
object SerialVersionUIDs {
  def main(args: Array[String]): Unit = {
    val classes = Files.readString(Paths.get(args(0))).linesIterator.map(_.split('\t')).toList
    classes.groupBy(_(2)).foreach { case (file, cs) =>
      val path = Paths.get(file)
      val out = new StringBuilder(Files.readString(path))
      cs.sortBy(-_(0).toInt).foreach { case Array(at, name, _) =>
        val uid = ObjectStreamClass.lookup(Class.forName(name, false, getClass.getClassLoader)).getSerialVersionUID
        out.insert(at.toInt, s"@SerialVersionUID(${uid}L) ")
      }
      Files.writeString(path, out.toString)
    }
  }
}
