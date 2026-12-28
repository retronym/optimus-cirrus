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
package optimus.platform.util

/** Runs code that is given as text, which needs a compiler at run time. */
object RuntimeExecutor {
  def execute[T](code: String, inst: T)(implicit tag: optimus.reflect.universe.WeakTypeTag[T]): Any =
    throw new UnsupportedOperationException("Scala 3 has no compiler that runs code given as text")
}
