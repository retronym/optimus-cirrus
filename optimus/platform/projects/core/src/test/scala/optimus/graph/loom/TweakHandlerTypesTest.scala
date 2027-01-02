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
package optimus.graph.loom

import optimus.tools.scalacplugins.entity.EntityPlugin
import optimus.tools.scalacplugins.entity.reporter.OptimusErrors
import optimus.tools.scalacplugins.entity.reporter.OptimusMessageRegistry
import org.junit.Assert._
import org.junit.Test

import scala.reflect.internal.util.BatchSourceFile
import scala.reflect.io.VirtualDirectory
import scala.tools.nsc.Global
import scala.tools.nsc.Settings
import scala.tools.nsc.plugins.Plugin
import scala.tools.nsc.reporters.StoreReporter

/** The loom agent calls tweak handlers by their exact descriptor, so a type that differs has to fail at compile time. */
class TweakHandlerTypesTest {
  import TweakHandlerTypesTest._

  private val wrongResult = List(OptimusErrors.WRONG_TWEAK_HANDLER_RETURN_TYPE.id.sn)
  private val wrongParams = List(OptimusErrors.WRONG_TWEAK_HANDLER_PARAM_TYPE.id.sn)

  @Test def correctTypes(): Unit = Seq(
    "def foo_:=(v: Int): Seq[Tweak] = Tweaks.byValue(bar := v)",
    "def foo_:=(v: Int) = Tweaks.byValue(bar := v)",
    "@node(tweak = true) def baz(i: Int)(s: String): Int = i; def baz_:=(v: Int, i: Int, s: String): Seq[Tweak] = Nil",
    "@node(tweak = true) def gen: T = t; def gen_:=(v: T): Seq[Tweak] = Nil"
  ).foreach(assertErrors(_, loom = Nil, classic = Nil))

  @Test def wrongResultType(): Unit =
    assertErrors("def foo_:=(v: Int): Int = v", loom = wrongResult, classic = wrongResult)

  @Test def wrongParameterTypes(): Unit = Seq(
    "def foo_:=(v: String): Seq[Tweak] = Nil",
    "def foo_:=(v: Int, w: Int): Seq[Tweak] = Nil",
    "@node(tweak = true) def baz(i: Int): Int = i; def baz_:=(v: Int): Seq[Tweak] = Nil"
  ).foreach(assertErrors(_, loom = wrongParams, classic = wrongParams))

  /** Without loom, the compiler generates the call and can adapt these. */
  @Test def subtypeOfTheResult(): Unit =
    assertErrors("def foo_:=(v: Int): List[Tweak] = Nil", loom = wrongResult, classic = Nil)

  @Test def generatedHandlerOfBackedNode(): Unit =
    assertEquals(Nil, compile("@backed @node(tweak = true) def baz: Int = 1", loom = true, annotation = "@stored"))

  @Test def loomOff(): Unit = {
    val handler = "def foo_:=(v: Int): List[Tweak] = Nil"
    assertEquals(Nil, compile(handler, loom = true, annotation = "@loomOff"))
  }

  private def assertErrors(handler: String, loom: List[Int], classic: List[Int]): Unit = {
    assertEquals(s"loom: $handler", loom, compile(handler, loom = true))
    assertEquals(s"without loom: $handler", classic, compile(handler, loom = false))
  }
}

object TweakHandlerTypesTest {

  /** Returns the number of each error. Compiles up to the phase that reports wrong handlers. */
  private def compile(handler: String, loom: Boolean, annotation: String = ""): List[Int] = {
    val settings = new Settings
    settings.classpath.value = System.getProperty("java.class.path")
    settings.outputDirs.setSingleOutput(new VirtualDirectory("out", None))
    settings.stopAfter.value = List("optimus_asyncgraph")
    settings.pluginOptions.value = List(s"entity:loom:$loom")
    val reporter = new StoreReporter(settings)
    val global = new Global(settings, reporter) {
      override protected def loadRoughPluginsList(): List[Plugin] = List(new EntityPlugin(this))
    }
    val source = s"""import optimus.platform._
      |object Api extends optimus.core.CoreAPI
      |import Api._
      |$annotation @entity class E[T](val t: T) {
      |  @node(tweak = true) def foo: Int = bar
      |  @node(tweak = true) def bar: Int = 1
      |  $handler
      |}""".stripMargin
    new global.Run().compileSources(List(new BatchSourceFile("E.scala", source)))
    reporter.infos.toList.filter(_.severity == reporter.ERROR).map { i =>
      OptimusMessageRegistry.getOriginalMessage(i.msg)._1
    }
  }
}
