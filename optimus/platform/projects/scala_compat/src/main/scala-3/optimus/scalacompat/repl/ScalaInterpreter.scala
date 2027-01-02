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
package optimus.scalacompat.repl

/** Stands in for the interpreter of the profiler's console, which scala_compat implements with the 2.13 REPL. */
class ScalaInterpreter(out: java.io.Writer) {
  def interpret(line: String, truncate: Boolean): Results.Result = { out.write("The console is not ported to Scala 3 yet"); Results.Error }
  def complete(line: String, cursor: Int): Completions = Completions.NoCompletions
}
final case class Completions(cursor: Int, candidates: List[String])
object Completions { val NoCompletions: Completions = Completions(-1, Nil) }
object Results {
  sealed trait Result
  case object Success extends Result
  case object Error extends Result
  case object Incomplete extends Result
}
