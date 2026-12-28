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
package optimus.utils

import scala.quoted.*

object CaseObjectExtractor {
  inline def extractFieldValueToCaseObjects[K, T](inline extractor: T => K): Map[K, T] = ${
    CaseObjectExtractorImpl.getClassNamesImpl[K, T]('extractor)
  }
}

object CaseObjectExtractorImpl {
  def getClassNamesImpl[K: Type, T: Type](extractor: Expr[T => K])(using Quotes): Expr[Map[K, T]] = {
    import quotes.reflect.*
    val sym = TypeRepr.of[T].typeSymbol
    if (!sym.isClassDef) report.errorAndAbort(s"${sym.fullName} must be an object")

    def fieldName(t: Term): String = t match {
      case Inlined(_, Nil, u)            => fieldName(u)
      case Lambda(_, Select(_, name))    => name
      case Lambda(_, Inlined(_, Nil, u)) => u match { case Select(_, name) => name; case _ => fieldName(u) }
      case _ => report.errorAndAbort(s"Extractor must access symbol ${extractor.show}")
    }
    val name = fieldName(extractor.asTerm)

    val members = sym.companionModule.fieldMembers.filter(m => m.flags.is(Flags.Module) && !m.flags.is(Flags.Package)).map { m =>
      val instance = Ref(m)
      '{ (${ Select.unique(instance, name).asExprOf[K] }, ${ instance.asExprOf[T] }) }
    }
    val entries = Varargs(members)
    '{ Map($entries*) }
  }
}
