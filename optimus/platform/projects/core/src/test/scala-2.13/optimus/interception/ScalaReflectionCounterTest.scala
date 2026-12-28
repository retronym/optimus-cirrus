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
package optimus.interception

import java.util.function.{Function => JFunction}

import optimus.ScalaReflectionCounter
import optimus.ScalaReflectionCounter.Kind
import org.junit.Assert._
import org.junit.Test

import scala.jdk.CollectionConverters._

class ScalaReflectionCounterTest {
  import ScalaReflectionCounterTest._

  private def uses(cls: Class[_]): Map[(String, String), (Kind, Long)] =
    ScalaReflectionCounter.snapshot.asScala.collect {
      case u if u.className == cls.getName =>
        (u.method, u.callee.split('.').last) -> (u.kind, u.count)
    }.toMap

  @Test def countsEachCall(): Unit = {
    val names = new Transforming(classOf[NamesOfClass]).create()
    assertEquals("String", names("a string"))
    assertEquals("Integer", names(Int.box(1)))
    val found = uses(classOf[NamesOfClass])
    assertEquals((Kind.OTHER, 2L), found(("apply", "classSymbol")))
    assertEquals((Kind.OTHER, 2L), found(("apply", "runtimeMirror")))
    assertEquals("loaded, but never run", (Kind.OTHER, 0L), found(("neverCalled", "staticModule")))
    assertFalse(found.keys.exists(_._2 == "universe"))
  }

  @Test def recognisesTypeTags(): Unit = {
    assertEquals("List[Int]", new Transforming(classOf[NameOfType]).create()("ignored"))
    val found = uses(classOf[NameOfType])
    assertEquals((Kind.TAG, 1L), found(("apply", "typeOf")))
    assertEquals("the mirror is for the tag", (Kind.TAG, 1L), found(("apply", "runtimeMirror")))
    // Printing the type starts from an existing type
    assertEquals((Kind.OTHER, 1L), found(("apply", "toString")))
  }

  @Test def transformingAgainKeepsTheCount(): Unit = {
    new Transforming(classOf[Again]).create()("x")
    new Transforming(classOf[Again]).create()("x")
    assertEquals((Kind.OTHER, 2L), uses(classOf[Again])(("apply", "classSymbol")))
  }

  @Test def leavesOtherClassesAlone(): Unit =
    assertNull(new Transforming(classOf[NoReflection]).transformed)

  @Test def leavesClassesAloneThatCannotSeeTheAgent(): Unit = {
    val hiding = new ClassLoader(getClass.getClassLoader) {
      override def loadClass(name: String, resolve: Boolean): Class[_] =
        if (name == classOf[ScalaReflectionCounter].getName) throw new ClassNotFoundException(name)
        else super.loadClass(name, resolve)
    }
    val loader = new Transforming(classOf[Hidden], hiding)
    assertNull(loader.transformed)
    assertEquals("String", loader.create()("a string"))
  }
}

object ScalaReflectionCounterTest {
  import optimus.reflect.universe._

  private def loaderOf(x: Any) = Option(x.getClass.getClassLoader).getOrElse(getClass.getClassLoader)

  class NamesOfClass extends JFunction[Any, String] {
    def apply(x: Any): String = runtimeMirror(loaderOf(x)).classSymbol(x.getClass).name.toString
    def neverCalled(m: Mirror): Any = m.staticModule("scala.Predef")
  }
  class NameOfType extends JFunction[Any, String] {
    def apply(x: Any): String = typeOf[List[Int]].toString
  }
  class Again extends JFunction[Any, String] {
    def apply(x: Any): String = runtimeMirror(loaderOf(x)).classSymbol(x.getClass).name.toString
  }
  class Hidden extends JFunction[Any, String] {
    def apply(x: Any): String = runtimeMirror(loaderOf(x)).classSymbol(x.getClass).name.toString
  }
  class NoReflection extends JFunction[Any, String] {
    def apply(x: Any): String = x.toString
  }

  /** Defines its own copy of a class and those nested in it, changed as the agent would change them. */
  class Transforming(cls: Class[_], parent: ClassLoader = getClass.getClassLoader) extends ClassLoader(parent) {
    private def original(name: String) = {
      val in = cls.getResourceAsStream("/" + name.replace('.', '/') + ".class")
      try in.readAllBytes()
      finally in.close()
    }
    private def transform(name: String) =
      new ScalaReflectionCounter().transform(this, name.replace('.', '/'), null, null, original(name))
    def transformed: Array[Byte] = transform(cls.getName)

    override def loadClass(name: String, resolve: Boolean): Class[_] =
      if (name != cls.getName && !name.startsWith(cls.getName + "$")) super.loadClass(name, resolve)
      else
        Option(findLoadedClass(name)).getOrElse {
          val bytes = Option(transform(name)).getOrElse(original(name))
          defineClass(name, bytes, 0, bytes.length)
        }

    def create(): JFunction[Any, String] =
      loadClass(cls.getName).getDeclaredConstructor().newInstance().asInstanceOf[JFunction[Any, String]]
  }
}
