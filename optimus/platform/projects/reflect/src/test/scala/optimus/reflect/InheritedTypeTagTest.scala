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
package optimus.reflect

import optimus.reflect.universe._
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

object Day extends Enumeration {
  type Day = Value
  val Mon, Tue = Value
}
object Colour extends Enumeration {
  type Colour = Value
  val Red = Value
}
class Shapes {
  class Shape
}
object Shapes extends Shapes {
  type Alias = Shape
  type Many = List[Shape]
}
class Weekdays extends Enumeration {
  val tag: TypeTag[Value] = typeTag[Value]
}

/** An alias of an inherited type still belongs to the object that inherits it. */
class InheritedTypeTagTest {
  private def owner(tpe: Type): String = tpe.dealias match {
    case TypeRef(pre, _, _) => pre.typeSymbol.fullName
  }

  @Test def aliasOfEnumerationValue(): Unit = {
    assertEquals("optimus.reflect.Day", owner(typeOf[Day.Day]))
    assertTrue(typeOf[Day.Day] =:= typeOf[Day.Value])
    assertTrue(typeOf[Day.Day] <:< typeOf[Enumeration#Value])
    assertFalse(typeOf[Day.Day] =:= typeOf[Enumeration#Value])
    assertFalse(typeOf[Day.Day] =:= typeOf[Colour.Colour])
  }

  @Test def aliasAsTypeArgument(): Unit =
    assertEquals("optimus.reflect.Day", owner(typeOf[Option[Day.Day]].typeArgs.head))

  @Test def aliasOfInheritedClass(): Unit = {
    assertEquals("optimus.reflect.Shapes", owner(typeOf[Shapes.Alias]))
    assertTrue(typeOf[Shapes.Alias] =:= typeOf[Shapes.Shape])
    assertTrue(typeOf[Shapes.Many].dealias.typeArgs.head =:= typeOf[Shapes.Shape])
  }

  @Test def weakTag(): Unit =
    assertEquals("optimus.reflect.Day", owner(weakTypeOf[Day.Day]))

  @Test def inheritedTypeInsideItsClass(): Unit =
    assertEquals("optimus.reflect.Weekdays", owner((new Weekdays).tag.tpe))

  @Test def inheritedTypeInsideLocalClass(): Unit = {
    class Local extends Enumeration {
      val tag: WeakTypeTag[Value] = weakTypeTag[Value]
    }
    assertTrue((new Local).tag.tpe <:< typeOf[Enumeration#Value])
  }
}
