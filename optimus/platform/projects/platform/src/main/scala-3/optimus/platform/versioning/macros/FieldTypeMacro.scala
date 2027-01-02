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
package optimus.platform.versioning.macros

import scala.language.`3.4`
import optimus.platform.*
import optimus.platform.storable.*
import optimus.platform.versioning.RegisteredFieldType

import scala.collection.immutable.{ListMap, SortedSet, TreeMap as SortedMapImpl}
import scala.quoted.*

/** The compile-time counterpart of `TypeOps.fieldType` in VersioningUtilsBase. The order of the tests has to be the same. */
object FieldTypeMacro {
  def fieldType(using Quotes)(tpe: quotes.reflect.TypeRepr): Expr[RegisteredFieldType] = {
    import quotes.reflect.*
    val t = tpe.widenByName.widen match { case AnnotatedType(u, _) => u.dealias; case u => u.dealias }
    val sym = t.classSymbol.getOrElse(t.typeSymbol)
    val args = t.typeArgs.map { case TypeBounds(_, hi) => hi; case a => a }
    val fts = Ref(Symbol.requiredModule("optimus.platform.versioning.RegisteredFieldType"))
    def member(n: String) = Select.unique(fts, n)
    def obj(n: String) = member(n).asExprOf[RegisteredFieldType]
    def named(n: String, name: String = sym.fullName) = Apply(Select.unique(member(n), "apply"), List(Literal(StringConstant(name)))).asExprOf[RegisteredFieldType]
    def of(n: String, extra: Term*) = Apply(Select.unique(member(n), "apply"), args.map(a => fieldType(a).asTerm) ++ extra).asExprOf[RegisteredFieldType]
    def annotated(n: String) = sym.annotations.find(_.tpe.typeSymbol.fullName == s"optimus.platform.$n")
    def is(names: String*) = names.exists(n => t.baseClasses.exists(_.fullName == n))

    val simple = List(
      "Boolean" -> List("scala.Boolean", "java.lang.Boolean"), "Byte" -> List("scala.Byte", "java.lang.Byte"),
      "Char" -> List("scala.Char", "java.lang.Character"), "Double" -> List("scala.Double", "java.lang.Double"),
      "Float" -> List("scala.Float", "java.lang.Float"), "Int" -> List("scala.Int", "java.lang.Integer"),
      "Long" -> List("scala.Long", "java.lang.Long"), "Short" -> List("scala.Short", "java.lang.Short"),
      "String" -> List("java.lang.String"), "Unit" -> List("scala.Unit"), "BigDecimal" -> List("scala.math.BigDecimal"),
      "MsUuid" -> List("msjava.base.util.uuid.MSUuid"), "ChainedID" -> List("optimus.breadcrumbs.ChainedID"),
      "MsUnique" -> List("optimus.platform.storable.MSUnique")).find((_, cs) => is(cs*)).map(_._1)
    val time = List("Instant", "Period", "ZonedDateTime", "Duration", "YearMonth", "Year", "LocalDate", "LocalTime", "OffsetTime", "ZoneId")
      .find(n => is(s"java.time.$n"))

    if (annotated("entity").nonEmpty) named("EntityReference")
    else if (annotated("event").nonEmpty) named("BusinessEventReference")
    else if (annotated("embeddable").nonEmpty) {
      // Any use of the parameter counts, as on 2.13.
      val custom = annotated("embeddable").exists { case Apply(_, List(NamedArg("customPickling", _))) => true; case _ => false }
      if (custom) named("Unknown") else named("Embeddable")
    } else if (t <:< TypeRepr.of[ReferenceHolder[?]] && args.size == 1) named("ReferenceHolder", args.head.typeSymbol.fullName)
    else if (simple.nonEmpty) obj(simple.get)
    else if (is("java.lang.Enum")) named("JavaEnum")
    else if (t <:< TypeRepr.of[Enumeration#Value]) named("ScalaEnum")
    else if (is("optimus.datatype.PIIElement")) named("PIIElement")
    else if ((2 to 10).contains(args.size) && is(s"scala.Tuple${args.size}")) of(s"Tuple${args.size}")
    else if (time.nonEmpty) obj(time.get)
    else if (t <:< TypeRepr.of[ListMap[?, Any]] && args.size == 2) of("ListMap")
    else if (t <:< TypeRepr.of[SortedMapImpl[?, Any]] && args.size == 2) of("TreeMap")
    else if (t <:< TypeRepr.of[Map[?, Any]] && args.size == 2) of("Map")
    else if (t <:< TypeRepr.of[Option[Any]] && args.size == 1) of("Option")
    else if (is("optimus.platform.Compressed") && args.size == 1) of("Compressed")
    else if (t <:< TypeRepr.of[Array[?]] && args.size == 1) of("Array")
    else if (t <:< TypeRepr.of[ImmutableArray[?]] && args.size == 1) of("ImmutableArray")
    else if (t <:< TypeRepr.of[Seq[Any]] && args.size == 1) of("Seq")
    else if (is("optimus.platform.CovariantSet") && args.size == 1) of("CovariantSet")
    else if (t <:< TypeRepr.of[SortedSet[?]] && args.size == 1) of("SortedSet")
    else if (t <:< TypeRepr.of[Set[?]] && args.size == 1) of("Set")
    else if (t <:< TypeRepr.of[Iterable[?]] && args.size == 1) of("Collection", Literal(StringConstant(sym.fullName)))
    else if (is("optimus.platform.cm.Knowable") && args.size == 1) of("Knowable")
    else if (t <:< TypeRepr.of[Product]) named("Product")
    else named("Unknown")
  }
}
