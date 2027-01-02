package optimus.workflow.utils

import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters._

/** Stands in for a class that the public export lacks. One string per line. */
object BuildCommonUtils {
  def writeStringsToFile(p: Path, strs: Iterable[String]): Unit = Files.write(p, strs.toSeq.asJava)
  def readStringsFromFile(p: Path): Seq[String] = Files.readAllLines(p).asScala.toList
}
