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
package optimus.platform.names

import optimus.platform.relational.persistence.protocol.TypeInfoEncoder
import org.junit.Test

import scala.jdk.CollectionConverters._

class QueryNamesTest {

  /** Type names in serialized queries. */
  @Test def encodedTypes(): Unit =
    GoldenNames.check(
      "query-types.txt",
      CorpusTypeInfos.all.map { case (label, info) =>
        val encoder = new TypeInfoEncoder
        encoder(info)
        label -> encoder.types
          .map { t =>
            val parts = Seq(
              "class" -> t.getConcreteClassName,
              "interfaces" -> t.getInterfaceNamesList.asScala.mkString(","),
              "params" -> t.getConstructorParamsList.asScala
                .map(p => s"${p.getParamName}: ${p.getClassName}")
                .mkString(","),
              "structural" -> t.getStructuralMethodsList.asScala.mkString(",")
            )
            (t.getName +: parts.collect { case (k, v) if v.nonEmpty => s"$k=$v" }).mkString(" ")
          }
          .mkString(" | ")
      }
    )
}
