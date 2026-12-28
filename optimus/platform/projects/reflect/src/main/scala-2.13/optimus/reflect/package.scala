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
package optimus

import scala.language.experimental.macros
import scala.reflect.macros.blackbox

/**
 * Runtime reflection with one source for both Scala versions. Import from here in place of scala.reflect.runtime.
 *
 * On 2.13 this is scala.reflect.runtime itself, so the types are interchangeable. Scala 3 has no scala-reflect: there, the
 * operations that Optimus uses are implemented over TASTy and Java reflection.
 */
package object reflect {
  type JavaUniverse = scala.reflect.runtime.JavaUniverse

  val universe: scala.reflect.runtime.universe.type = scala.reflect.runtime.universe

  /** A mirror of the class loader of the class that calls this, as in scala.reflect.runtime. */
  def currentMirror: universe.Mirror = macro ReflectMacros.currentMirror
}

package reflect {
  private[reflect] object ReflectMacros {
    def currentMirror(c: blackbox.Context): c.Tree = {
      import c.universe._
      val caller = c.reifyEnclosingRuntimeClass
      if (caller.isEmpty) c.abort(c.enclosingPosition, "call site does not have an enclosing class")
      q"_root_.optimus.reflect.universe.runtimeMirror($caller.getClassLoader)"
    }
  }
}
