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
package optimus.buildtool

import optimus.buildtool.app.NoBuildInstrumentation
import optimus.buildtool.app.OptimusBuildToolCmdLine
import optimus.buildtool.app.OptimusBuildToolImpl
import optimus.buildtool.config.ScopeId
import optimus.buildtool.files.Directory
import optimus.buildtool.testing.GoldenResults
import optimus.buildtool.trace._
import optimus.buildtool.utils.AssetUtils
import optimus.buildtool.utils.Utils
import optimus.graph.cache.CauseGraphMBean
import optimus.graph.cache.Caches
import optimus.platform._
import optimus.utils.app.FlexibleBooleanOptionHandler
import org.junit.Test
import org.kohsuke.args4j.CmdLineParser

import java.lang.management.ManagementFactory
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.TimeUnit
import java.util.jar.Manifest
import java.util.zip.GZIPInputStream
import java.util.zip.ZipFile
import scala.jdk.CollectionConverters._

/** Starts the buildtool without a connection to the DAL, which it doesn't use and the export has no server for. */
object BuildWithoutDal {
  def main(args: Array[String]): Unit = {
    EvaluationContext.initializeWithNewInitialTime(UntweakedScenarioState(RuntimeEnvironment.minimal))
    OptimusBuildTool.main(args)
  }
}

/**
 * Builds a small workspace with the whole buildtool: configuration, dependency resolution, zinc, the artifact cache and
 * its fingerprints. Changes the sources in between, to see what is built again.
 *
 * -Dtest.maven.repo names a directory with the Scala compiler in the layout of Maven Central. The workspace uses a
 * repository that doesn't exist, so nothing is downloaded.
 */
class BuildTest {
  private val template = Paths.get(getClass.getResource("/build/src/workspace.obt").toURI).getParent
  private val root = Files.createTempDirectory("obt-build-test").toRealPath()
  private val src = root.resolve("src")
  private val results = new GoldenResults("build", Seq(root.toString -> "WORKSPACE", sys.props("java.home") -> "JDK"))
  import results.record

  /** Which compilers ran for which scopes. */
  private class Compilations extends DefaultObtTraceListener {
    val started = new ConcurrentLinkedQueue[String]
    override def startTask(scope: ScopeId, category: CategoryTrace, time: Instant): TaskTrace = {
      category match {
        case Signatures | Outline | Scala | Java | Runconf => started.add(s"$scope $category")
        case _                                             =>
      }
      NoOpTaskTrace
    }
  }

  private val args = Seq(
    "--workspaceDir", root.toString, "--sourceDir", src.toString, "--depCopyDir", root.resolve("depcopy").toString,
    "--breadcrumbs", "false", "--credentialFiles", "", "--scopesToBuild", "acme.libs", "--install")

  /** Builds the way a user does, in a process of its own. */
  private def buildFromCommandLine(label: String): Unit = {
    val jvm = ManagementFactory.getRuntimeMXBean
    val out = root.resolve("console.txt")
    val command = Seq(sys.props("java.home") + "/bin/java") ++ jvm.getInputArguments.asScala ++
      Seq("-cp", jvm.getClassPath, "optimus.buildtool.BuildWithoutDal") ++ args
    val process = new ProcessBuilder(command.asJava).directory(root.toFile).redirectErrorStream(true)
      .redirectOutput(out.toFile).start()
    if (!process.waitFor(2, TimeUnit.MINUTES)) process.destroyForcibly()
    record(s"$label exit code")(process.waitFor())
    // The rest comes from the platform, and depends on the machine.
    val platform = Seq("Entity Agent", "LWARNING", "ERROR ChainedID", "ERROR GCNative")
    Files.readAllLines(out).asScala.filterNot(l => platform.exists(l.startsWith)).foreach { l =>
      record(s"$label console")(l.replaceAll("in [\\d.]+m?s at \\S+", "in TIME"))
    }
  }

  private def build(label: String): Unit = {
    // As if the build ran in a process of its own.
    Caches.clearAllCachesWithLocal(CauseGraphMBean)
    EvaluationContext.initializeWithNewInitialTime(
      UntweakedScenarioState(RuntimeEnvironment.minimal))
    val cmdLine = new OptimusBuildToolCmdLine
    CmdLineParser.registerHandler(classOf[Boolean], classOf[FlexibleBooleanOptionHandler])
    new CmdLineParser(cmdLine).parseArgument(args.asJava)
    val impl = OptimusBuildToolImpl(cmdLine, NoBuildInstrumentation, None)
    val compilations = new Compilations
    impl.obtConfig.messages.values.flatten.toSeq.map(_.toString).sorted.foreach(m => record(s"$label configuration")(m))
    val result = ObtTrace.withListeners(Seq(compilations, impl.countingTrace)) {
      impl.standardBuilder().build(impl.scopeSelector.scopes(None))
    }
    impl.close()
    record(s"$label successful")(result.successful)
    compilations.started.asScala.toSeq.sorted.foreach(c => record(s"$label ran")(c))
    val messages = result.messageArtifacts.flatMap(a => a.messages.map(m => s"${a.id} $m"))
    messages.sorted.foreach(m => record(s"$label message")(m))
  }

  private def files(dir: Path): Seq[Path] = {
    val all = Files.walk(dir)
    try all.iterator.asScala.filter(Files.isRegularFile(_)).toList.sorted
    finally all.close()
  }

  private def hash(bytes: Array[Byte]): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).take(8).map(b => f"$b%02x").mkString

  /** Names contain a hash of the fingerprint, which decides whether an artifact in the cache can be used. */
  private def recordOutputs(label: String): Unit = files(root.resolve("build_obt")).foreach { f =>
    val name = root.relativize(f).toString
    // These fingerprints contain the path of the workspace.
    record(s"$label output")(if (name.contains("/pathing")) name.replaceAll("HASH\\w+", "HASH") else name)
    if (name.endsWith(".jar")) {
      val jar = new ZipFile(f.toFile)
      try jar.entries.asScala.filterNot(_.isDirectory).toList.sortBy(_.getName).foreach { e =>
        def in = jar.getInputStream(e)
        if (e.getName == "META-INF/MANIFEST.MF")
          new Manifest(in).getMainAttributes.asScala.toSeq.map { case (k, v) => s"$k=$v" }.sorted
            .foreach(a => record(s"$label   manifest")(withoutPathingHash(a)))
        // The analysis contains the time of the compilation.
        else if (e.getName.endsWith(".bin")) record(s"$label   entry")(e.getName)
        else record(s"$label   entry")(s"${e.getName} ${hash(in.readAllBytes())}")
      } finally jar.close()
    } else if (name.endsWith(".mgz") || name.endsWith(".rgz")) {
      val in = new GZIPInputStream(Files.newInputStream(f))
      try record(s"$label   json")(new String(in.readAllBytes())) finally in.close()
    } else if (name.endsWith(".json")) {
      record(s"$label   json")(new String(Files.readAllBytes(f)).replaceAll("\"timestamp\":\"[^\"]*", "\"timestamp\":\"TIME"))
    } else if (name.contains("fingerprint"))
      Utils.readStringsFromFile(f).foreach(l => record(s"$label   line")(withoutPathingHash(l)))
  }

  private def withoutPathingHash(s: String) = s.replaceAll("(/pathing/[\\w.]+)HASH\\w+", "$1HASH")

  private def edit(file: String)(change: String => String): Unit = {
    val path = src.resolve("acme/libs").resolve(file)
    Files.write(path, change(new String(Files.readAllBytes(path))).getBytes)
  }

  private def copy(from: Path, to: Path): Unit = files(from).foreach { f =>
    val target = to.resolve(from.relativize(f).toString)
    Files.createDirectories(target.getParent)
    Files.copy(f, target)
  }

  @Test def build(): Unit = try {
    copy(template, src)
    val jdk = s"""jdks.${Runtime.version.feature}.home = "${sys.props("java.home")}""""
    Files.write(src.resolve("dependencies/jdk.obt"), jdk.getBytes)
    copy(Paths.get(sys.props("test.maven.repo")), root.resolve("depcopy/https/repo.invalid/maven2"))
    val shape = "base/src/main/scala/acme/Shape.scala"
    build("clean")
    recordOutputs("clean")
    build("unchanged")
    edit(shape)(_.replace("side * side", "math.pow(side, 2)"))
    build("body changed")
    edit(shape)(_.replace("def area: Double }", "def area: Double; def sides: Int = 4 }"))
    build("signature changed")
    edit(shape)(_.replace("def sides: Int = 4", "def sides: Int = missing"))
    build("broken")
    buildFromCommandLine("broken, command line")
    copyBack(shape)
    build("restored")
    buildFromCommandLine("restored, command line")
    results.check()
  } finally AssetUtils.recursivelyDelete(Directory(root))

  private def copyBack(file: String): Unit =
    edit(file)(_ => new String(Files.readAllBytes(template.resolve("acme/libs").resolve(file))))
}
