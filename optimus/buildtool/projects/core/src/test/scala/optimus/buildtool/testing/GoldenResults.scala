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
package optimus.buildtool.testing

import org.junit.Assert.assertEquals

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Paths
import scala.collection.mutable
import scala.util.control.NonFatal

/**
 * Records what code returns and compares it with the results in src/test/resources/golden, so that a change of
 * compiler or library shows up even where nobody thought to assert something.
 *
 * With -Dgolden.out=DIR, writes the results to DIR first, to compare two builds or to update the stored ones.
 */
class GoldenResults(name: String, replace: Seq[(String, String)] = Nil) {
  private val lines = mutable.ArrayBuffer[String]()

  def record(label: String)(value: => Any): Unit = {
    val text =
      try render(value)
      catch { case NonFatal(e) => s"throws ${e.getClass.getName}: ${e.getMessage}" }
    val clean = replace.foldLeft(s"$label = $text") { case (t, (from, to)) => t.replace(from, to) }
    // Objects without a toString print their identity, which differs in every run
    lines += clean.replaceAll("@[0-9a-f]{1,8}\\b", "@ID").replace("\r", "\\r").replace("\n", "\\n")
  }

  // Arrays print as their identity
  private def render(value: Any): String = value match {
    case a: Array[_] => a.map(render).mkString("Array(", ", ", ")")
    case other       => String.valueOf(other)
  }

  def check(): Unit = {
    val actual = lines.mkString("", "\n", "\n")
    sys.props.get("golden.out").foreach { dir =>
      Files.createDirectories(Paths.get(dir))
      Files.write(Paths.get(dir, s"$name.txt"), actual.getBytes(UTF_8))
    }
    val in = getClass.getResourceAsStream(s"/golden/$name.txt")
    val expected = if (in == null) "" else try new String(in.readAllBytes(), UTF_8) finally in.close()
    expected.linesIterator.zipAll(actual.linesIterator, "<no line>", "<no line>").zipWithIndex.foreach { case ((e, a), i) =>
      assertEquals(s"$name.txt line ${i + 1}", e, a)
    }
  }
}
