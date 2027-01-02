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
package optimus.platform.util.dalschema

import optimus.platform._
import optimus.platform.util.dalschema.test._
import org.junit.Assert.assertEquals
import org.junit.Test

package test {
  @embeddable final case class Price(amount: Int, currency: String)

  @stored @entity class Place(val street: String, val city: String) {
    @key def address: (String, String) = (street, city)
  }

  @stored(projected = true) @entity class Trade(
      @key val id: Int,
      val name: String,
      @indexed val desk: String,
      @projected val book: String,
      val price: Price) {
    @indexed(unique = true) def byName: String = name
    @indexed def byCurrency: String = price.currency
    @projected def amount: Int = price.amount
    @node def size: Int = price.amount
    def label: String = name
  }
}

class SchemaFieldsTest {
  private def fields(cls: Class[_]): Set[String] = ClassInfo.fromName(cls.getName).fields().map(_.name).toSet

  @Test def keyDefIsField(): Unit =
    assertEquals(Set("street", "city", "address"), fields(classOf[Place]))

  /** Adding a def here changes the schema that callers see. */
  @Test def otherDefsAreNotFields(): Unit =
    assertEquals(Set("id", "name", "desk", "book", "price"), fields(classOf[Trade]))

  @Test def annotatedVals(): Unit = {
    val all = ClassInfo.fromName(classOf[Trade].getName).fields()
    assertEquals(Set("id"), all.filter(_.isKey).map(_.name).toSet)
    assertEquals(Set("desk"), all.filter(_.isIndexed).map(_.name).toSet)
    assertEquals(Set("book"), all.filter(_.isProjected).map(_.name).toSet)
  }
}
