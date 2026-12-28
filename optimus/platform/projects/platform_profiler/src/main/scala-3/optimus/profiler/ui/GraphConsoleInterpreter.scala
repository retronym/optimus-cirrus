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
package optimus.profiler.ui

import optimus.scalacompat.repl.ScalaInterpreter

import java.io.Writer

/** What the console needs from the compiler of the running Scala version. */
private[ui] trait GraphConsoleInterpreter {
  private[ui] def createInterpreter(buffer: Writer, executeFirst: String): ScalaInterpreter = new ScalaInterpreter(buffer)

  def getType[T](jclasz: Class[T]): String = jclasz.getName
}
