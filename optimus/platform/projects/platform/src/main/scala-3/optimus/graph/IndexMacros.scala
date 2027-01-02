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
package optimus.graph

import scala.language.`3.4`
import optimus.platform.*
import optimus.platform.internal.MacroTrees
import optimus.platform.internal.OptimusReporter
import optimus.platform.pickling.Registry
import optimus.platform.pickling.TypeDescOf
import optimus.platform.relational.LambdaReifier3
import optimus.platform.relational.PostMacroRewriter
import optimus.platform.relational.tree.*
import optimus.platform.storable.*
import optimus.platform.versioning.macros.FieldTypeMacro

import optimus.tools.scalacplugins.entity.reporter.DALAlarms
import optimus.tools.scalacplugins.entity.reporter.OptimusMacroAlarmBuilder2
import optimus.tools.scalacplugins.entity.reporter.RelationalAlarms

import scala.quoted.*

private[graph] trait PluginSupportMacros {
  inline def genProjectedMember[E, T](name: String, indexed: Boolean, queryable: Boolean, inline f: E => T): MemberDescriptor =
    ${ IndexMacros.projectedMember[E, T]('name, 'indexed, 'queryable) }

  inline def genReifiedLambda[T](inline f: T): LambdaElement = ${ IndexMacros.reifiedLambda[T]('f) }
}

private[graph] trait IndexFind[E <: Entity, R] { self: IndexFindImpl[E, R] =>
  inline def find(inline key: Any): Iterable[E] = ${ IndexMacros.find[E, R]('{ this: IndexFindImpl[E, R] }, 'key, '{ false }) }
  inline def findEntitledOnly(inline key: Any): Iterable[E] = ${ IndexMacros.find[E, R]('{ this: IndexFindImpl[E, R] }, 'key, '{ true }) }
}

private[graph] trait EventIndexFind[E <: BusinessEvent, R] { self: EventIndexPropertyInfo[E, R] =>
  inline def find(inline key: Any): Iterable[E] = ${ IndexMacros.findEvents[E, R]('{ this: EventIndexPropertyInfo[E, R] }, 'key, '{ false }) }
  inline def findEntitledOnly(inline key: Any): Iterable[E] = ${ IndexMacros.findEvents[E, R]('{ this: EventIndexPropertyInfo[E, R] }, 'key, '{ true }) }
}

/** Finds entities by an index among those that another entity refers to. */
private[graph] trait ErefFilterFind[E <: Entity, R] {
  def makeKey(key: R): Key[E]
  def name(): String

  inline def find(inline keyValue: R, inline entityIter: Iterable[E]): Iterable[E] =
    ${ IndexMacros.findWithErefFilter[E, R]('{ this.makeKey(keyValue) }, '{ this.name() }, 'keyValue, 'entityIter) }
}

object IndexMacros {

  /** A key of a collection index may be one element of the collection. */
  private def keyOf[R: Type](key: Expr[Any], mismatch: OptimusMacroAlarmBuilder2)(using Quotes): Expr[R] = {
    import quotes.reflect.*
    val (tpe, r) = (key.asTerm.tpe.widen, TypeRepr.of[R].dealias)
    def fail(expected: TypeRepr) = OptimusReporter.abort(mismatch(expected.show, tpe.show), key)
    def one = r.typeArgs.size == 1
    if (key.asTerm.tpe <:< r) key.asExprOf[R]
    else if (r <:< TypeRepr.of[Set[?]] && one)
      if (tpe <:< r.typeArgs.head) '{ Set.apply[Any]($key).asInstanceOf[R] } else fail(r.typeArgs.head)
    else if (r <:< TypeRepr.of[Iterable[?]] && one)
      if (tpe <:< r.typeArgs.head) '{ List.apply[Any]($key).asInstanceOf[R] } else fail(r.typeArgs.head)
    else fail(r)
  }

  def find[E <: Entity: Type, R: Type](info: Expr[IndexFindImpl[E, R]], key: Expr[Any], entitledOnly: Expr[Boolean])(using Quotes): Expr[Iterable[E]] = {
    val k = keyOf[R](key, DALAlarms.MISMATCHED_ENTITY_INDEX_TYPE)
    '{ $info.$findByPropType($k, $entitledOnly) }
  }

  def findEvents[E <: BusinessEvent: Type, R: Type](info: Expr[EventIndexPropertyInfo[E, R]], key: Expr[Any], entitledOnly: Expr[Boolean])(
      using Quotes): Expr[Iterable[E]] = {
    val k = keyOf[R](key, DALAlarms.MISMATCHED_EVENT_INDEX_TYPE)
    '{ $info.$findByPropType($k, $entitledOnly) }
  }

  def findWithErefFilter[E <: Entity: Type, R: Type](
      key: Expr[Key[E]],
      name: Expr[String],
      value: Expr[R],
      entities: Expr[Iterable[E]])(using Quotes): Expr[Iterable[E]] = {
    import quotes.reflect.*
    val entity = MacroTrees.body(entities.asTerm)
    val matches = '{ (e: E) => e.getClass.getMethod($name).invoke(e) == $value }
    entity match {
      case prop @ Select(entity, _) if entity.tpe <:< TypeRepr.of[Entity] =>
        val (node, owner) = (prop.asExprOf[Iterable[E]], entity.asExprOf[Entity])
        '{ PluginSupport.findEntitiesWithErefFilterImpl[E, R]($key, nodeKeyOf($node), $matches, $owner.dal$temporalContext) }
      case _ => '{ $entities.filter($matches) }
    }
  }

  def reifiedLambda[T: Type](f: Expr[T])(using Quotes): Expr[LambdaElement] = {
    val lambda = LambdaReifier3.reifyOption(f).getOrElse(OptimusReporter.abort(RelationalAlarms.CANNOT_REIFY_ERROR("unsupported code"), f))
    '{ PostMacroRewriter.rewrite($lambda) }
  }

  def projectedMember[E: Type, T: Type](name: Expr[String], indexed: Expr[Boolean], queryable: Expr[Boolean])(using Quotes): Expr[MemberDescriptor] = {
    val fieldType = FieldTypeMacro.fieldType(quotes.reflect.TypeRepr.of[T])
    val desc = Expr.summon[TypeDescOf[T]].getOrElse(
      quotes.reflect.report.errorAndAbort(s"No TypeDesc for ${Type.show[T]}"))
    val unpickler = '{ Registry.unpicklerOf[T](using $desc) }
    '{
      new RuntimeFieldDescriptor(
        TypeInfo.noInfo[E],
        $name,
        typeInfo[T],
        Map("fieldType" -> $fieldType, "unpickler" -> $unpickler, "indexed" -> $indexed, "queryable" -> $queryable)
      ).asInstanceOf[MemberDescriptor]
    }
  }
}
