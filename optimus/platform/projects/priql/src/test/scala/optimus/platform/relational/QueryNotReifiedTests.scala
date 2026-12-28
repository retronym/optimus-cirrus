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
package optimus.platform.relational

import optimus.tools.scalacplugins.entity.StagingPlugin
import optimus.tools.scalacplugins.entity.reporter.OptimusMessageRegistry
import optimus.tools.scalacplugins.entity.reporter.RelationalAlarms
import org.junit.Assert._
import org.junit.Test

import scala.reflect.internal.util.BatchSourceFile
import scala.tools.nsc.Global
import scala.tools.nsc.Settings
import scala.tools.nsc.plugins.Plugin
import scala.tools.nsc.reporters.StoreReporter

class QueryNotReifiedTests {
  import QueryNotReifiedTests._

  @Test def functionValue(): Unit =
    assertNotReified("rows.filter(>>>pred)", "a function value, not a function literal")

  @Test def blockWithLocalDefinition(): Unit =
    assertNotReified("rows.map(t => >>>{ val x = t.qty; x + 1 })", "Block is not supported")

  @Test def forWithMidstreamAssignment(): Unit =
    assertNotReified("for (t <- rows; >>>n = t.qty * 2) yield n + 1", "Block is not supported")

  @Test def innermostExpressionIsReported(): Unit =
    assertNotReified("rows.filter(t => t.qty > 1 && >>>{ val x = t.qty; x > 2 })", "Block is not supported")

  @Test def unsupportedQueryOperator(): Unit =
    assertNotReified("rows.map(t => rows.union>>>(rows))", "Unsupported Query operator: union")

  @Test def reifiedQueriesAreSilent(): Unit = Seq(
    "rows.filter(t => t.qty > 7 && t.name == \"a\")",
    "rows.map(t => (t.name, t.qty)).map { case (n, q) => n + q }",
    "rows.flatMap(t => rows.filter(u => u.name == t.name))",
    "for (t <- rows if t.qty > 7) yield t.name"
  ).foreach(q => assertEquals(q, Nil, compile(q, debug = true)))

  @Test def offByDefault(): Unit =
    assertEquals(Nil, compile("rows.filter(pred)", debug = false))

  /** `>>>` marks the expected position. */
  private def assertNotReified(query: String, reason: String): Unit =
    compile(query.replace(">>>", ""), debug = true) match {
      case List((column, message)) =>
        assertTrue(message, message.contains(reason))
        assertEquals(message, query.indexOf(">>>"), column)
      case other => fail(s"expected one message, got $other")
    }
}

object QueryNotReifiedTests {
  private val prefix =
    """import optimus.platform._
      |import optimus.platform.relational._
      |trait Row { def qty: Int; def name: String }
      |class Queries(rows: Query[Row], pred: Row => Boolean) {
      |def q = {
      |""".stripMargin

  /** Returns the offset within `query` and the text of each [[RelationalAlarms.QUERY_NOT_REIFIED]] message. */
  private def compile(query: String, debug: Boolean): List[(Int, String)] = {
    val settings = new Settings
    settings.classpath.value = System.getProperty("java.class.path")
    settings.Yrangepos.value = true
    settings.stopAfter.value = List("typer")
    settings.pluginOptions.value = List(s"staging:debug:$debug")
    val reporter = new StoreReporter(settings)
    val global = new Global(settings, reporter) {
      override protected def loadRoughPluginsList(): List[Plugin] = List(new StagingPlugin(this))
    }
    new global.Run().compileSources(List(new BatchSourceFile("Queries.scala", s"$prefix$query\n}}")))
    val messages = reporter.infos.toList
    assertEquals(Nil, messages.filter(_.severity == reporter.ERROR))
    messages.collect {
      case i if OptimusMessageRegistry.getOriginalMessage(i.msg)._1 == RelationalAlarms.QUERY_NOT_REIFIED.id.sn =>
        (i.pos.point - prefix.length, i.msg)
    }
  }
}
