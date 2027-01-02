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

import optimus.platform._
import optimus.platform.internal.OptimusReporter
import optimus.platform.pickling._
import optimus.platform.relational.LambdaReifier
import optimus.platform.relational.PostMacroRewriter
import optimus.platform.relational.tree._
import optimus.platform.storable._
import optimus.platform.versioning.RegisteredFieldType
import optimus.platform.versioning.macros.VersioningMacroUtils
import optimus.tools.scalacplugins.entity.reporter.DALAlarms

import scala.annotation.StaticAnnotation
import scala.language.experimental.macros
import scala.reflect.macros.blackbox.Context

private[graph] trait PluginSupportMacros {
  def genProjectedMember[E, T](name: String, indexed: Boolean, queryable: Boolean, f: E => T): MemberDescriptor =
    macro IndexMacros.genProjectedMemberMacro[E, T]

  def genReifiedLambda[T](f: T): LambdaElement = macro IndexMacros.genReifiedLambdaMacro[T]
}

private[graph] trait IndexFind[E <: Entity, R] {
  @IndexPropertyInfoMacro.EntitledOnlyParam(false)
  def find(key: Any): Iterable[E] = macro IndexPropertyInfoMacro.findImpl[E, R]
  @IndexPropertyInfoMacro.EntitledOnlyParam(true)
  def findEntitledOnly(key: Any): Iterable[E] = macro IndexPropertyInfoMacro.findImpl[E, R]
}

private[graph] trait EventIndexFind[E <: BusinessEvent, R] {
  @EventIndexPropertyInfoMacro.EntitledOnlyParam(false)
  def find(key: Any): Iterable[E] = macro EventIndexPropertyInfoMacro.findImpl[E, R]
  @EventIndexPropertyInfoMacro.EntitledOnlyParam(true)
  def findEntitledOnly(key: Any): Iterable[E] = macro EventIndexPropertyInfoMacro.findImpl[E, R]
}

/** Finds entities by an index among those that another entity refers to. */
private[graph] trait ErefFilterFind[E <: Entity, R] {
  def find(keyValue: R, entityIter: Iterable[E]): Iterable[E] =
    macro IndexMacros.findEntitiesWithErefFilterMacro[E, R]
}

object IndexMacros {
  def genProjectedMemberMacro[E: c.WeakTypeTag, T: c.WeakTypeTag](
      c: Context)(name: c.Expr[String], indexed: c.Expr[Boolean], queryable: c.Expr[Boolean], f: c.Expr[E => T]) = {
    new GenProjectedMemberMacros[c.type](c).genProjectedMember[E, T](name, indexed, queryable, f)
  }

  def genReifiedLambdaMacro[T: c.WeakTypeTag](c: Context)(f: c.Expr[T]): c.Expr[LambdaElement] = {
    val lam = new LambdaReifier[c.type](c).reify(f.tree)
    c.universe.reify { PostMacroRewriter.rewrite(lam.splice) }
  }

  def findEntitiesWithErefFilterMacro[E <: Entity: c.WeakTypeTag, R: c.WeakTypeTag](
      c: Context)(keyValue: c.Expr[R], entityIter: c.Expr[Iterable[E]]): c.Expr[Iterable[E]] = {
    import c.universe._
    val callerPrefixExpr = c.prefix.asInstanceOf[Expr[BaseIndexPropertyInfo[E, R]]]
    val keyExpr = reify(callerPrefixExpr.splice.makeKey(keyValue.splice))
    val filterCondExpr = reify { (e: E) =>
      e.getClass.getMethod(callerPrefixExpr.splice.name()).invoke(e) == keyValue.splice
    }

    entityIter.tree match {
      case t @ Select(entity, entityPropName) if entity.tpe <:< typeOf[Entity] =>
        val entityPropNodeKeyExpr =
          c.Expr[NodeKey[_]](q"optimus.platform.nodeKeyOf($entity.${entityPropName.toTermName})")
        val loadContextExpr = c.Expr[TemporalContext](Select(entity, TermName("dal$temporalContext")))
        reify(
          PluginSupport.findEntitiesWithErefFilterImpl(
            keyExpr.splice,
            entityPropNodeKeyExpr.splice,
            filterCondExpr.splice,
            loadContextExpr.splice))
      case _ => reify(entityIter.splice filter filterCondExpr.splice)
    }
  }
}

object IndexPropertyInfoMacro {
  class EntitledOnlyParam(value: Boolean) extends StaticAnnotation

  def findImpl[E <: Entity, R: c.WeakTypeTag](c: Context)(key: c.Expr[Any]): c.Expr[Iterable[E]] = {
    import c.universe._
    val paramType = c.weakTypeOf[R]
    val caller = c.prefix.asInstanceOf[c.Expr[IndexFindImpl[E, R]]]
    val entitledOnlyParam = c.macroApplication.symbol.annotations
      .find(_.tree.tpe <:< typeOf[this.EntitledOnlyParam])
      .flatMap(_.tree.children.tail.collectFirst({ case Literal(Constant(b: Boolean)) => b }))
      .getOrElse(false)
    val exprEntitleOnlyParam = c.Expr[Boolean](Literal(Constant(entitledOnlyParam)))

    def reportTypeError(expect: Any, actual: Any): c.Expr[Iterable[E]] = {
      OptimusReporter.alarm(c, DALAlarms.MISMATCHED_ENTITY_INDEX_TYPE)(key.tree.pos, expect, actual)
      c.Expr[Iterable[E]](EmptyTree)
    }

    if (key.tree.tpe <:< paramType) {
      reify(
        caller.splice.$findByPropType(c.Expr[R](key.tree).splice, exprEntitleOnlyParam.splice)
      ) // this will go back to normal call
    } else if (paramType <:< c.weakTypeOf[Set[_]] && paramType.typeArgs.size == 1) {
      if (key.tree.tpe <:< paramType.typeArgs.head)
        reify(caller.splice.$findByPropType(Set.apply(key.splice).asInstanceOf[R], exprEntitleOnlyParam.splice))
      else
        reportTypeError(paramType.typeArgs.head, key.actualType)
    } else if (paramType <:< c.weakTypeOf[Traversable[_]] && paramType.typeArgs.size == 1) {
      if (key.tree.tpe <:< paramType.typeArgs.head)
        reify(
          caller.splice.$findByPropType(List.apply(key.splice).asInstanceOf[R], exprEntitleOnlyParam.splice)
        ) // we can define a new findCollection method and do special logic there
      else
        reportTypeError(paramType.typeArgs.head, key.actualType)
    } else {
      reportTypeError(paramType, key.actualType)
    }
  }
}

object EventIndexPropertyInfoMacro {
  class EntitledOnlyParam(value: Boolean) extends StaticAnnotation

  def findImpl[E <: BusinessEvent, R: c.WeakTypeTag](c: Context)(key: c.Expr[Any]): c.Expr[Iterable[E]] = {
    import c.universe._
    val paramType = c.weakTypeOf[R]
    val caller = c.prefix.asInstanceOf[c.Expr[EventIndexPropertyInfo[E, R]]]
    val entitledOnlyParam = c.macroApplication.symbol.annotations
      .find(_.tree.tpe <:< typeOf[this.EntitledOnlyParam])
      .flatMap(_.tree.children.tail.collectFirst({ case Literal(Constant(b: Boolean)) => b }))
      .getOrElse(false)
    val exprEntitleOnlyParam = c.Expr[Boolean](Literal(Constant(entitledOnlyParam)))

    if (key.tree.tpe <:< paramType)
      reify(
        caller.splice.$findByPropType(c.Expr[R](key.tree).splice, exprEntitleOnlyParam.splice)
      ) // this will go back to normal call
    else if (
      paramType <:< c
        .weakTypeOf[Set[_]] && (paramType.typeArgs.size == 1 && key.tree.tpe <:< paramType.typeArgs.head)
    )
      reify(
        caller.splice.$findByPropType(Set.apply(key.splice).asInstanceOf[R], exprEntitleOnlyParam.splice)
      ) // we can define a new findCollection method and do special logic there
    else if (
      paramType <:< c
        .weakTypeOf[Traversable[_]] && (paramType.typeArgs.size == 1 && key.tree.tpe <:< paramType.typeArgs.head)
    )
      reify(
        caller.splice.$findByPropType(List.apply(key.splice).asInstanceOf[R], exprEntitleOnlyParam.splice)
      ) // we can define a new findCollection method and do special logic there
    else {
      OptimusReporter.alarm(c, DALAlarms.MISMATCHED_EVENT_INDEX_TYPE)(key.tree.pos, paramType, key.actualType)
      c.Expr[Iterable[E]](EmptyTree)
    }
  }
}

class GenProjectedMemberMacros[C <: Context](val c: C) extends VersioningMacroUtils[C] {
  import c.universe._

  private val PicklingMacroUtils = new PicklingMacroUtils[c.type](c)

  def genProjectedMember[E: c.WeakTypeTag, T: c.WeakTypeTag](
      name: c.Expr[String],
      indexed: c.Expr[Boolean],
      queryable: c.Expr[Boolean],
      f: c.Expr[E => T]): c.Expr[MemberDescriptor] = {
    val ft = c.Expr[RegisteredFieldType](trees.registeredFieldType(weakTypeOf[T].fieldType))
    val T = c.weakTypeOf[T]
    val unpickler = c.Expr[Unpickler[T]] {
      PicklingMacroUtils.selectRegistryUnpicklerMethod(T)
    }
    val typeInfo = c.Expr[TypeInfo[T]](q"optimus.platform.relational.tree.typeInfo[$T]")
    reify {
      // we are not interested in the reflect type, we only generate this for
      // '@projected def' that references embeddable attribute path
      new RuntimeFieldDescriptor(
        TypeInfo.noInfo[E],
        name.splice,
        typeInfo.splice,
        Map(
          "fieldType" -> ft.splice,
          "unpickler" -> unpickler.splice,
          "indexed" -> indexed.splice,
          "queryable" -> queryable.splice)
      ).asInstanceOf[MemberDescriptor]
    }
  }
}
