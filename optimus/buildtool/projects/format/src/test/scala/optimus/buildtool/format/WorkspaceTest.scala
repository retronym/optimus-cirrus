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
package optimus.buildtool.format

import com.typesafe.config.Config
import com.typesafe.config.ConfigFactory
import optimus.buildtool.config.CodeFlaggingRule
import optimus.buildtool.files.Directory
import optimus.buildtool.files.RelativePath
import optimus.buildtool.testing.GoldenResults
import org.junit.Test

import java.nio.file.Path
import java.nio.file.Paths
import scala.jdk.CollectionConverters._

/** Loads a workspace that uses most features of the .obt files, and broken variants of it. */
class WorkspaceTest {
  private val resources: Path = Paths.get(getClass.getResource("/workspace/good/bundles.obt").toURI).getParent.getParent
  // Not where the files are, so that paths and the hashes made from them are the same on every machine
  private val workspaceSrcRoot = Directory(Paths.get("/ws/src"))

  /** The good workspace, with the files of one directory of `bad` in place of its own. */
  private class Loader(overlay: Option[String]) extends ObtFile.ScanningLoader {
    private val good = ObtFile.FilesystemLoader(Directory(resources.resolve("good")))
    private val bad = overlay.map(o => ObtFile.FilesystemLoader(Directory(resources.resolve("bad").resolve(o))))
    private def loaderFor(file: ObtFile): ObtFile.ScanningLoader = bad.filter(_.exists(file)).getOrElse(good)

    override def exists(file: ObtFile): Boolean = loaderFor(file).exists(file)
    override def apply(file: ObtFile): Result[Config] = loaderFor(file)(file)
    override def absolutePath(file: ObtFile): Path = loaderFor(file).absolutePath(file)
    override def files(dir: RelativePath): Seq[RelativePath] =
      (good.files(dir) ++ bad.toSeq.flatMap(_.files(dir))).distinct.sortBy(_.pathString)
  }

  private def load(overlay: Option[String], useMavenLibs: Boolean = false): Result[WorkspaceDefinition] =
    WorkspaceDefinition.load(
      "ws",
      workspaceSrcRoot,
      ConfigFactory.parseString("scalaVersionAF = 2.13.18"),
      Map("ci" -> "true", "a.b" -> "c").asJava,
      new Loader(overlay),
      Seq("linux-el8", "windows"),
      useMavenLibs
    )

  private def goldenResults(name: String) = new GoldenResults(name, Seq(resources.toString -> "RESOURCES"))

  private def recordProblems(results: GoldenResults, label: String, result: Result[_]): Unit = {
    results.record(s"$label succeeds")(result.isInstanceOf[Success[_]])
    // The order varies: the hashes of config values depend on the identity of an enum
    result.problems.map(_.toString).sorted.foreach(p => results.record(s"$label problem")(p))
  }

  @Test def workspace(): Unit = {
    val results = goldenResults("workspace")
    import results.record
    Seq(false, true).foreach { maven =>
      val label = if (maven) "maven" else "afs"
      val loaded = load(None, maven)
      recordProblems(results, label, loaded)
      loaded.map { ws =>
        record(s"$label properties")(ws.config.config.root.render(renderOptions))
        record(s"$label bundles")(ws.structure.bundles)
        record(s"$label files")(ws.structure.allFiles.map(_.path))
        ws.structure.moduleSets.toSeq.sortBy(_._1.name).foreach { case (id, ms) => record(s"$label $id")(ms) }
        record(s"$label resolvers")(ws.resolvers)
        val deps = ws.dependencies.jvmDependencies
        deps.dependencies.all.zipWithIndex.foreach { case (d, i) => record(s"$label dependency $i")(d) }
        record(s"$label substitutions")(deps.dependencies.substitutions)
        record(s"$label dependency sets")(deps.dependencySets)
        record(s"$label native dependencies")(deps.nativeDependencies)
        record(s"$label excludes")(deps.globalExcludes)
        record(s"$label maven definition")(deps.mavenDefinition)
        record(s"$label jdks")(ws.dependencies.jdkDependencies)
        record(s"$label python")(ws.dependencies.pythonDependencies)
        record(s"$label app validator")(ws.appValidator)
        record(s"$label substitution rules")(ws.runConfSubstitutionsValidator.toHashableString)
        record(s"$label docker")(ws.dockerStructure)
        record(s"$label rules")(ws.globalRules)
        ws.globalRules.rules.toSeq.flatMap(_.rules).foreach { r =>
          record(s"$label fingerprint of rule ${r.key}")(CodeFlaggingRule.fingerprint(r))
        }
        record(s"$label fingerprints diff")(ws.fingerprintsDiffConfig)
        record(s"$label runtime dependency cache")(ws.runtimeDependencyCacheConfiguration)
        val scopes = ws.scopes.toSeq.sortBy(_._1.toString)
        scopes.foreach { case (id, scope) =>
          val cfg = scope.configuration
          scope.productElementNames.zip(scope.productIterator).foreach { case (field, value) =>
            if (field != "configuration") record(s"$label $id $field")(value)
          }
          cfg.productElementNames.zip(cfg.productIterator).foreach { case (field, value) =>
            record(s"$label $id configuration.$field")(value)
          }
          record(s"$label $id warnings fingerprint")(cfg.scalacConfig.warnings.fingerprint)
          record(s"$label $id cpp fingerprint")(cfg.cppConfigs.flatMap(_.fingerprint))
          record(s"$label $id web fingerprint")(cfg.webConfig.map(_.fingerprint))
          record(s"$label $id dependency fingerprints")(
            cfg.dependencies.allExternal.externalDeps(maven).map(_.fingerprint("Dep")))
          record(s"$label $id json")(ScopeDefinitionCompiler.asJson(scope, maven).compactPrint)
        }
        scopes.groupBy(_._1.fullModule).toSeq.sortBy(_._1.toString).foreach { case (module, inModule) =>
          record(s"$label $module formatted")(ScopeDefinition.prettyPrint(inModule.map(_._2)))
        }
      }
    }
    record("mischief")(MischiefStructure.load(new Loader(None)))
    record("mischief active")(MischiefStructure.checkIfActive(new Loader(None)))
    record("freezer")(FreezerStructure.load(new Loader(None)))
    results.check()
  }

  @Test def badWorkspaces(): Unit = {
    val results = goldenResults("badWorkspaces")
    Seq("syntax", "module-cycle", "mistakes").foreach(o => recordProblems(results, o, load(Some(o))))
    results.record("mischief")(MischiefStructure.load(new Loader(Some("mistakes"))))
    results.record("freezer")(FreezerStructure.load(new Loader(Some("mistakes"))))
    results.check()
  }

  private def renderOptions = com.typesafe.config.ConfigRenderOptions.concise()
}
