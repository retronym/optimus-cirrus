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

import optimus.platform.names.corpus._
import optimus.platform.relational.tree.TypeInfo
import optimus.platform.relational.tree.TypeInfo.{summon => info}

/** The types whose relational names are recorded, shared by the core and priql tests. */
object CorpusTypeInfos {
  private def of[T](t: => T)(implicit info: TypeInfo[T]): TypeInfo[T] = info
  private val inferredAnonymous = of(new { val total = 1; val label = "" })
  private val inferredCommonParent = of(if (System.nanoTime > 0) Tree.Empty else Tree.Node(Tree.Empty, Tree.Empty))
  private val inferredTuple = of((1, Holder.In(1), Tree.Empty))

  val all: Seq[(String, TypeInfo[_])] = Seq(
    "int" -> info[Int],
    "unit" -> info[Unit],
    "any" -> info[Any],
    "anyRef" -> info[AnyRef],
    "string" -> info[String],
    "topLevel" -> info[TopLevel],
    "nested" -> info[Holder.In],
    "nestedObject" -> info[Holder.Leaf.type],
    "nestedTrait" -> info[Holder.Trait],
    "nestedModule" -> info[Holder.Module.type],
    "deep" -> info[Holder.Deep.Deeper],
    "inPackageObject" -> info[InPackageObject],
    "inner" -> info[Outer#Inner],
    "oddClass" -> info[`odd-class`],
    "symbolicClass" -> info[+++],
    "dollarClass" -> info[$dollar],
    "aliasOfNested" -> info[AliasOfNested],
    "aliasOfList" -> info[AliasOfList[Int]],
    "scalaEnum" -> info[Day.Day],
    "nestedScalaEnum" -> info[Holder.Colour.Value],
    "javaEnum" -> info[java.util.concurrent.TimeUnit],
    "nestedJavaEnum" -> info[java.lang.Thread.State],
    "generic" -> info[Box[Int]],
    "genericNested" -> info[Map[String, Seq[Box[Holder.In]]]],
    "wildcard" -> info[Box[_]],
    "option" -> info[Option[Holder.In]],
    "tuple" -> info[(Int, Holder.In)],
    "function" -> info[Int => String],
    "arrayOfInt" -> info[Array[Int]],
    "arrayOfNested" -> info[Array[Holder.In]],
    "arrayOfArray" -> info[Array[Array[String]]],
    "entity" -> info[Person],
    "entityTrait" -> info[HasName],
    "nestedEntity" -> info[Holder.NestedEntity],
    "entityObject" -> info[Singleton.type],
    "embeddableTrait" -> info[Tree],
    "embeddableChild" -> info[Tree.Node],
    "intersection" -> info[HasName with Holder.Trait],
    "refinement" -> info[Holder.Trait { def extra: Int }],
    "structural" -> info[AnyRef { val total: Int; val label: String }],
    "inferredAnonymous" -> inferredAnonymous,
    "inferredCommonParent" -> inferredCommonParent,
    "inferredTuple" -> inferredTuple
  )
}
