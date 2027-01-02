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
package optimus.buildtool.runconf

import com.typesafe.config.ConfigFactory
import optimus.buildtool.config.ModuleId
import optimus.buildtool.config.ParentId
import optimus.buildtool.config.WorkspaceId
import optimus.buildtool.runconf.compile.CompileResult
import optimus.buildtool.runconf.compile.Compiler
import optimus.buildtool.runconf.compile.ExternalCache
import optimus.buildtool.runconf.compile.InputFile
import optimus.buildtool.runconf.compile.RunEnv
import optimus.buildtool.testing.GoldenResults
import optimus.buildtool.utils.OS.Linux
import optimus.buildtool.utils.OS.Windows
import org.junit.Test

import java.nio.charset.StandardCharsets.UTF_8
import java.nio.file.Files
import java.nio.file.Paths
import java.util.Properties

class RunConfTest {
  private val module = ModuleId("acme", "web", "server")
  private val env = Map("USER" -> "joe", "HOME" -> "/home/joe", "TEMP" -> "/tmp")
  private val strato = ConfigFactory.parseString("""
    javaOptionFiltering = "true"
    javaVersion = "17.0.1"
    javaProject = "openjdk"
  """)

  private def input(name: String, scope: ParentId): InputFile = {
    val path = Paths.get(getClass.getResource(s"/runconfs/$name.runconf").toURI)
    InputFile(scope, new String(Files.readAllBytes(path), UTF_8), origin = Paths.get(s"acme/web/server/$name.runconf"))
  }

  private def compile(runEnv: RunEnv, cache: ExternalCache, files: String*): CompileResult =
    Compiler.compile(
      input("root", WorkspaceId) +: files.map(input(_, module)),
      sourceRoot = Paths.get("/src"),
      config = strato,
      runEnv = runEnv,
      projectProperties = ConfigFactory.parseString("versions { a = 1 }"),
      enableDTC = false,
      systemProperties = new Properties,
      externalCache = cache,
      envProperties = env,
      installPathOverride = Some(Paths.get("/install")),
      reportDuplicates = true
    )

  private def record(g: GoldenResults, label: String, r: => CompileResult): Unit = {
    // Everything that can throw is inside a record call, so that a failure is a result too
    g.record(s"$label problems")(r.problems.size)
    g.record(s"$label run confs")(r.runConfs.size)
    val result = scala.util.Try(r).getOrElse(CompileResult.empty)
    result.problems.zipWithIndex.foreach { case (p, i) => g.record(s"$label problem $i")(p) }
    result.templates.foreach(t => g.record(s"$label template ${t.name}")(t))
    result.runConfs.foreach { c =>
      g.record(s"$label ${c.runConfId}")(c)
      g.record(s"$label ${c.runConfId} fields")(c.asInstanceOf[Product].productIterator.toList)
      g.record(s"$label ${c.runConfId} windows")((c.javaOptsForWindows, c.envForWindows))
      g.record(s"$label ${c.runConfId} evaluated")((c.evalJavaOpts(env), c.evalEnv(env)))
    }
  }

  @Test def runConfs(): Unit = {
    val g = new GoldenResults("runConfs")
    for {
      (name, runEnv) <- Seq("linux" -> RunEnv.Cmdline("1.2", Linux), "windows ide" -> RunEnv.Ide(Windows))
      file <- Seq("good", "bad", "syntax", "substitution")
    } record(g, s"$name $file", compile(runEnv, new ExternalCache, file))
    val cache = new ExternalCache
    val first = compile(RunEnv.Cmdline("1.2", Linux), cache, "good")
    g.record("cached result is equal")(compile(RunEnv.Cmdline("1.2", Linux), cache, "good") == first)
    g.check()
  }
}
