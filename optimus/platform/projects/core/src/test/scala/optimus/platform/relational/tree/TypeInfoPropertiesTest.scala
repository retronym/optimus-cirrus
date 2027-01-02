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
package optimus.platform.relational.tree

import org.junit.Assert._
import org.junit.Test

/** The properties of a class have to be the same whether Scala 2.13 or Scala 3 compiled it. */
class TypeInfoPropertiesTest {
  import TypeInfoPropertiesTest._

  @Test def caseClass(): Unit = assertProperties(typeInfo[Position], "quantity", "symbol")

  @Test def genericCaseClass(): Unit = assertProperties(typeInfo[Box[String]], "content")

  @Test def subclassOfCaseClass(): Unit = assertProperties(typeInfo[Special], "note", "quantity", "symbol")

  @Test def memberOfCaseClass(): Unit = assertProperties(typeInfo[WithMember], "a", "twice")

  @Test def caseClassWithManyParameters(): Unit =
    assertProperties(typeInfo[Wide], "a", "b", "c", "d", "e", "f", "g", "h", "i", "j", "k")

  @Test def parameterNamedLikeSelector(): Unit = assertProperties(typeInfo[OwnSelector], "_1", "b")

  @Test def notCaseClass(): Unit = assertProperties(typeInfo[Plain], "_1", "a")

  @Test def tuples(): Unit = {
    assertTrue(typeInfo[(String, String)].propertyNames.toSet.contains("_1"))
    assertTrue(typeInfo[(String, String)].propertyNames.toSet.contains("_2"))
    assertTrue(typeInfo[(Int, Int)].propertyNames.toSet.contains("_2"))
    assertTrue(TypeInfoUtils.findAllPropertyMethod((1, 2).getClass, ignoreProxyFinal = true).contains("_2"))
  }

  @Test def readsValues(): Unit = {
    val info = typeInfo[Position]
    val row = Position("ibm", 3)
    assertEquals(List(3, "ibm"), info.propertyNames.map(n => info.propertyValue(n, row)).toList)
  }

  private def assertProperties(info: TypeInfo[_], names: String*): Unit =
    assertEquals(names.toList, info.propertyNames.toList.sorted)
}

object TypeInfoPropertiesTest {
  def typeInfo[T: TypeInfo]: TypeInfo[T] = implicitly[TypeInfo[T]]

  case class Position(symbol: String, quantity: Int)
  case class Box[A](content: A)
  class Special(val note: String) extends Base("ibm", 1)
  case class WithMember(a: Int) { def twice: Int = a * 2 }
  case class Wide(a: Int, b: Int, c: Int, d: Int, e: Int, f: Int, g: Int, h: Int, i: Int, j: Int, k: Int)
  case class OwnSelector(_1: Int, b: Int)
  class Plain(val a: Int) { def _1: Int = a }
  case class Base(symbol: String, quantity: Int)
}
