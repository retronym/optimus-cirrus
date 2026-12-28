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
import optimus.platform.pickling.PropertyMapOutputStream
import optimus.platform.pickling.Registry
import optimus.platform.versioning.RegisteredFieldType
import optimus.platform.versioning.runtime.TypeInfoRuntime
import org.junit.Test

import scala.reflect.runtime.universe.TypeTag

class StoredNamesTest {
  private def pickled[T: TypeTag](value: T): String = {
    val out = new PropertyMapOutputStream
    out.write(value, Registry.picklerOf[T])
    show(out.value)
  }

  // Sorted, because the order of properties is not part of the format.
  private def show(value: Any): String = value match {
    case m: Iterable[_] if m.nonEmpty && m.forall(_.isInstanceOf[(_, _)]) =>
      m.map { case (k, v) => s"$k: ${show(v)}" }.toSeq.sorted.mkString("{", ", ", "}")
    case xs: Iterable[_] => xs.map(show).mkString("[", ", ", "]")
    case x               => String.valueOf(x)
  }

  /** Tags and field names of embeddables in stored entities. */
  @Test def embeddables(): Unit =
    GoldenNames.check(
      "stored-embeddables.txt",
      Seq(
        "topLevel" -> pickled(TopLevel(1, "s")),
        "nested" -> pickled(Holder.In(1)),
        "nestedObject" -> pickled(Holder.Leaf),
        "deep" -> pickled(Holder.Deep.Deeper(1)),
        "fields" -> pickled(Fields(1, Holder.In(1), Some(Holder.In(2)), Box(3))),
        "generic" -> pickled(Box(Holder.In(1))),
        "node" -> pickled[Tree](Tree.Node(Tree.Empty, Outside(1))),
        "object" -> pickled[Tree](OutsideObject),
        "oddName" -> pickled[Tree](`Odd-Leaf`(1)),
        "scalaEnum" -> pickled(Day.Tue),
        "javaEnum" -> pickled(java.util.concurrent.TimeUnit.DAYS)
      )
    )

  /** Class, field and type names in the shapes that are registered for versioning, as they are stored. */
  @Test def shapes(): Unit =
    GoldenNames.check(
      "stored-shapes.txt",
      for {
        cls <- Seq[Class[_]](
          classOf[AllFields],
          classOf[Person],
          classOf[Holder.NestedEntity],
          classOf[TopLevel],
          classOf[Fields],
          classOf[Holder.In],
          classOf[Holder.Deep.Deeper],
          classOf[Tree.Node]
        )
        shape = TypeInfoRuntime.shapeOf(cls, matchEmbeddable = true)
        entry <- (s"${cls.getSimpleName}" -> shape.className) +:
          shape.fields.toSeq.map { case (field, tpe) =>
            s"${cls.getSimpleName}.$field" -> pickled(RegisteredFieldType.downCast(tpe))
          }
      } yield entry
    )
}
