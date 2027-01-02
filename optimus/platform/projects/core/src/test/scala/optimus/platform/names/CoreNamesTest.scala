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

import optimus.config.scoped.json.NodeConfigurationJson
import optimus.entity.ClassEntityInfo
import optimus.platform.metadatas.internal.ClassMetaData
import optimus.platform.names.corpus._
import optimus.platform.pickling.PropertyMapOutputStream
import optimus.platform.storable.EmbeddableCompanionBase
import optimus.platform.storable.EmbeddableTraitCompanionBase
import optimus.platform.storable.ModuleEntityToken
import optimus.platform.util.HierarchyManager
import org.junit.Test

class CoreNamesTest {
  private val entities: Seq[(String, ClassEntityInfo)] = Seq(
    "Person" -> Person.info,
    "HasName" -> HasName.info,
    "NestedEntity" -> Holder.NestedEntity.info,
    "AllFields" -> AllFields.info
  )

  /** Used in type names in query trees, notification subscriptions, and error messages. */
  @Test def typeInfoNames(): Unit =
    GoldenNames.check("typeinfo.txt", CorpusTypeInfos.all.map { case (label, info) => label -> info.name })

  /** Property types found by runtime reflection, and node names in configuration files. */
  @Test def propertyNames(): Unit = {
    GoldenNames.check(
      "properties.txt",
      for {
        (label, info) <- entities :+ ("Singleton" -> Singleton.$info)
        p <- info.properties.sortBy(_.name)
      } yield s"$label.${p.name}" -> s"${p.typeInfo.name} as ${NodeConfigurationJson.nodeName(p)}"
    )
  }

  /** Class names in stored entities, keys, queries, and references to entity objects. */
  @Test def entityNames(): Unit = {
    val out = new PropertyMapOutputStream
    out.writeEntity(Singleton)
    GoldenNames.check(
      "entities.txt",
      entities.map { case (label, info) => s"$label.class" -> info.runtimeClass.getName } ++
        entities.map { case (label, info) =>
          s"$label.baseTypes" -> info.baseTypes.map(_.runtimeClass.getName).toSeq.sorted.mkString(",")
        } :+ ("Singleton.token" -> out.value.asInstanceOf[ModuleEntityToken].className)
    )
  }

  /** The name that versioning registers transformers under. */
  @Test def shapeNames(): Unit =
    GoldenNames.check(
      "embeddable-shapes.txt",
      Seq[(String, Any)](
        "TopLevel" -> TopLevel,
        "Box" -> Box,
        "Fields" -> Fields,
        "In" -> Holder.In,
        "Deeper" -> Holder.Deep.Deeper,
        "Node" -> Tree.Node,
        "Labelled" -> Tree.Labelled,
        "Outside" -> Outside,
        "Odd-Leaf" -> `Odd-Leaf`
      ).map { case (label, companion) => label -> companion.asInstanceOf[EmbeddableCompanionBase].shapeName }
    )

  /** Tags accepted for the children of an embeddable trait. */
  @Test def embeddableChildNames(): Unit =
    GoldenNames.check(
      "embeddable-children.txt",
      for {
        (label, companion) <- Seq[(String, Any)]("Tree" -> Tree, "SubTree" -> SubTree)
        (tag, cls) <- companion.asInstanceOf[EmbeddableTraitCompanionBase].subtypeSimpleNameToClass.toSeq.sortBy(_._1)
      } yield s"$label.$tag" -> cls.getName
    )

  /** Class names in the metadata files that the entity plugin adds to jars. */
  @Test def metadataNames(): Unit = {
    def names(kind: String, metadata: collection.Map[String, ClassMetaData]) =
      metadata.toSeq.collect {
        case (name, m) if name.startsWith("optimus.platform.names.corpus") =>
          s"$kind.$name" -> m.allParents.map(_.fullClassName).toSeq.sorted.mkString(",")
      }.sorted
    GoldenNames.check(
      "metadata.txt",
      names("entity", HierarchyManager.entityHierarchyManager.metaData) ++
        names("stored", HierarchyManager.storedHierarchyManager.metaData) ++
        names("embeddable", HierarchyManager.embeddableHierarchyManager.metaData)
    )
  }
}
