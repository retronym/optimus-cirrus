/*
 * Morgan Stanley makes this available to you under the Apache License, Version 2.0 (the "License").
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0.
 * See the NOTICE file distributed with this work for additional information regarding copyright ownership.
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package optimus.reflect

import tastyquery.Classpaths.*
import java.nio.file.{Files, Path}
import java.util.zip.ZipFile
import scala.jdk.CollectionConverters.*

/** tasty-query's own loader reads every class file into memory first. This one lists names, and reads a file when asked. */
object LazyClasspath:
  def read(paths: List[Path]): Classpath = paths.map(p => if Files.isDirectory(p) then dir(p) else jar(p))

  private final class Entry(name: String, files: Iterator[(String, () => Array[Byte])]) extends ClasspathEntry:
    private val packages: List[Pkg] =
      files.filter((f, _) => (f.endsWith(".class") || f.endsWith(".tasty")) && !f.startsWith("META-INF") && !f.endsWith("module-info.class")).toList
        .groupBy((f, _) => f.lastIndexOf('/') match { case -1 => ""; case i => f.substring(0, i).replace('/', '.') })
        .map((p, fs) => new Pkg(p, fs.map((f, read) => (f.substring(f.lastIndexOf('/') + 1), read)))).toList
    def listAllPackages(): List[PackageData] = packages
    override def toString = name

  private final class Pkg(val dotSeparatedName: String, files: List[(String, () => Array[Byte])]) extends PackageData:
    private val classes: Map[String, Cls] = files.groupBy((f, _) => f.substring(0, f.length - 6)).map((n, fs) => n -> new Cls(n, fs.toMap))
    def listAllClassDatas(): List[ClassData] = classes.valuesIterator.toList
    def getClassDataByBinaryName(n: String): Option[ClassData] = classes.get(n)

  private final class Cls(val binaryName: String, files: Map[String, () => Array[Byte]]) extends ClassData:
    private def bytes(ext: String) = IArray.unsafeFromArray(files(binaryName + ext)())
    def hasTastyFile = files.contains(binaryName + ".tasty")
    def readTastyFileBytes() = bytes(".tasty")
    def hasClassFile = files.contains(binaryName + ".class")
    def readClassFileBytes() = bytes(".class")

  private def dir(root: Path): Entry =
    val fs = Files.walk(root)
    try new Entry(root.toString, fs.iterator.asScala.filter(Files.isRegularFile(_)).map(f => (root.relativize(f).toString.replace('\\', '/'), () => Files.readAllBytes(f))))
    finally fs.close()

  private def jar(p: Path): Entry =
    val zip = new ZipFile(p.toFile)
    new Entry(p.toString, zip.entries.asScala.filterNot(_.isDirectory).map(e => (e.getName, () => { val in = zip.getInputStream(e); try in.readAllBytes finally in.close() })))
