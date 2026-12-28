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

import org.junit.Assert.assertSame
import org.junit.Test

object CallerInOtherLoader {
  def loader: ClassLoader = currentMirror.classLoader
}

class CurrentMirrorTest {

  @Test def usesTheLoaderOfTheCaller(): Unit = {
    val caller = "optimus.reflect.CallerInOtherLoader"
    val here = getClass.getClassLoader
    val other = new ClassLoader(here) {
      override def loadClass(n: String, resolve: Boolean): Class[_] =
        if (n.startsWith(caller)) Option(findLoadedClass(n)).getOrElse {
          val in = here.getResourceAsStream(n.replace('.', '/') + ".class")
          val bytes =
            try in.readAllBytes()
            finally in.close()
          defineClass(n, bytes, 0, bytes.length)
        }
        else super.loadClass(n, resolve)
    }
    assertSame(other, Class.forName(caller, true, other).getMethod("loader").invoke(null))
    assertSame(here, CallerInOtherLoader.loader)
  }
}
