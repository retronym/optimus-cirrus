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
package optimus.platform.names

import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Paths

/**
 * Compares names that are stored, or sent to other processes, with the ones recorded in a resource file.
 *
 * A difference means that existing data, or a process on another version, may no longer be understood. To record new
 * names, run the test with -Doptimus.names.update=<directory of the resource file> and review the diff.
 */
object GoldenNames {
  def check(resource: String, names: Seq[(String, String)]): Unit = {
    val duplicates = names.groupBy(_._1).collect { case (label, entries) if entries.size > 1 => label }
    assertEquals("labels must be unique", Nil, duplicates.toList)
    val actual = names.map { case (label, name) => s"$label = $name\n" }.mkString
    Option(System.getProperty("optimus.names.update")) match {
      case Some(dir) =>
        Files.write(Paths.get(dir, resource), actual.getBytes(UTF_8))
        assumeTrue(s"recorded ${names.size} names in $dir/$resource", false)
      case None =>
        val stream = getClass.getResourceAsStream(resource)
        val expected = if (stream eq null) "" else new String(stream.readAllBytes(), UTF_8)
        assertEquals(resource, expected, actual)
    }
  }
}
