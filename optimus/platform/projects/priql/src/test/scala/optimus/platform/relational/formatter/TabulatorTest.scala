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
package optimus.platform.relational.formatter

import java.io.ByteArrayOutputStream

import optimus.platform._
import optimus.platform.relational._
import optimus.platform.relational.tree.TypeInfo
import org.junit.Assert._
import org.junit.Before
import org.junit.Test

/**
 * Checks which columns are shown for each kind of row. A row type that is inferred too widely still compiles, and only
 * shows up as missing columns.
 */
class TabulatorTest {
  import TabulatorTest._

  @Before def setup(): Unit = EvaluationContext.initializeWithoutRuntime()

  @Test def queryOfClass(): Unit = assertTable(show(holdings), "quantity symbol", "100 ba", "200 ibm")

  @Test def queryOfCaseClass(): Unit = assertTable(show(prices), "price symbol", "7 ba", "9 ibm")

  @Test def queryOfSubclass(): Unit =
    assertTable(show(from(Seq(new Special("ba", 1, "x")))), "note quantity symbol", "x 1 ba")

  @Test def queryOfPairs(): Unit =
    assertTable(show(holdings.map(h => (h, h))), "quantity symbol | quantity symbol", "100 ba | 100 ba", "200 ibm | 200 ibm")

  @Test def join(): Unit = assertTable(
    show(holdings.innerJoin(prices).on((h, p) => h.symbol == p.symbol)),
    "quantity symbol | price symbol",
    "100 ba | 7 ba",
    "200 ibm | 9 ibm")

  @Test def groupedQuery(): Unit =
    assertTable(show(holdings.groupBy(h => h.symbol)), "key | quantity symbol", "ba | 100 ba", "ibm | 200 ibm")

  @Test def queryOfNestedQueries(): Unit = {
    val nested: Query[(String, Query[Holding])] = holdings.groupBy(h => h.symbol)
    assertTable(show(nested), "key | quantity symbol", "ba | 100 ba", "ibm | 200 ibm")
  }

  @Test def queryProxy(): Unit =
    assertTable(show(new Holdings(holdings)), "quantity symbol", "100 ba", "200 ibm")

  @Test def collections(): Unit = {
    assertTable(show(rows), "quantity symbol", "100 ba", "200 ibm")
    assertTable(show(rows.toList), "quantity symbol", "100 ba", "200 ibm")
    assertTable(show(rows: Iterable[Holding]), "quantity symbol", "100 ba", "200 ibm")
  }

  @Test def mapRows(): Unit = assertTable(show(Seq(Map("b" -> 2, "a" -> 1))), "a b", "1 2")

  @Test def dynamicRows(): Unit = assertTable(show(holdings.untype), "quantity symbol", "100 ba", "200 ibm")

  @Test def explicitTypeArgument(): Unit =
    assertTable(show[Query[Holding]](holdings), "quantity symbol", "100 ba", "200 ibm")

  /** There is no `ClassTag` for `T` here. */
  @Test def helperWithTypeInfo(): Unit = {
    def helper[T: TypeInfo](q: Query[T]) = show(q)
    assertTable(helper(holdings), "quantity symbol", "100 ba", "200 ibm")
  }

  @Test def ownInstanceForBaseClass(): Unit = {
    implicit val own: TableDisplay.Tabulator[Iterable[Holding]] =
      TableDisplay.Tabulator.inlineTabulator[Holding](new CellFormatter[Holding] {
        def format(h: Holding): String = "own-" + h.symbol
      })
    assertTable(show(List(new Special("ba", 1, "x"))), "own-ba")
  }

  @Test def emptyQuery(): Unit = assertTable(show(holdings.filter(h => h.quantity > 1000)), "quantity symbol", "<empty relational>")

  @Test def csv(): Unit = {
    assertEquals(List("\"price\",\"symbol\"", "7,\"ba\"", "9,\"ibm\""), csvLines(prices))
    assertEquals(List("\"quantity\",\"symbol\"", "100,\"ba\"", "200,\"ibm\""), csvLines(holdings))
  }

  @Test def displaySafe(): Unit = assertTable(showSafe(prices), "price symbol", "7 ba", "9 ibm")

  private def assertTable(table: List[String], expected: String*): Unit = assertEquals(expected.toList, table)
}

object TabulatorTest {
  class Holding(val symbol: String, val quantity: Int)
  class Special(symbol: String, quantity: Int, val note: String) extends Holding(symbol, quantity)
  case class Price(symbol: String, price: Int)
  class Holdings(q: Query[Holding]) extends QueryProxy[Holding, RelationKey[Holding]](q)

  val rows: Seq[Holding] = Seq(new Holding("ba", 100), new Holding("ibm", 200))
  def holdings: Query[Holding] = from(rows)
  def prices: Query[Price] = from(Seq(Price("ba", 7), Price("ibm", 9)))

  /** The lines of the table without the rule, and with single spaces. */
  @entersGraph def show[S: TableDisplay.Tabulator](rows: S): List[String] = {
    val out = new ByteArrayOutputStream
    Query.displayTo(rows, out)
    lines(out)
  }

  @entersGraph def showSafe[S: TableDisplay.Tabulator](rows: S): List[String] = {
    val out = new ByteArrayOutputStream
    Query.displayToSafe(rows, out)
    lines(out)
  }

  @entersGraph def csvLines[S: Csv.Tabulator](rows: S): List[String] = {
    val out = new ByteArrayOutputStream
    Query.csvWriteTo(rows, out)
    lines(out)
  }

  private def lines(out: ByteArrayOutputStream): List[String] =
    out.toString.linesIterator.map(_.trim.replaceAll(" +", " ")).filterNot(_.matches("[-|]*")).toList
}
