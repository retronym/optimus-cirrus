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
package optimus.platform.internal

import scala.language.`3.4`
import optimus.graph.ReallyNontweakablePropertyInfo
import optimus.platform.*
import optimus.platform.storable.Storable

import optimus.tools.scalacplugins.entity.reporter.PluginMacrosAlarms

import scala.quoted.*

object PluginMacros {
  type NontweakablePropertyInfo = ReallyNontweakablePropertyInfo[?, ?]

  transparent inline def findInheritPropertyInfoForCompoundKey[E <: Storable](inline expr: E => Any): NontweakablePropertyInfo =
    ${ findInheritPropertyInfoForCompoundKeyImpl[E]('expr) }

  def findInheritPropertyInfoForCompoundKeyImpl[E <: Storable: Type](expr: Expr[E => Any])(using Quotes): Expr[NontweakablePropertyInfo] = {
    import quotes.reflect.*
    val prop = MacroTrees.selected(expr)
    TypeRepr.of[E].baseClasses.tail
      .map(_.companionModule)
      .find(m => m.exists && (m.moduleClass.declaredField(prop).exists || m.moduleClass.declaredMethod(prop).nonEmpty))
      .map(m => Select.unique(Ref(m), prop).asExprOf[NontweakablePropertyInfo])
      .getOrElse(OptimusReporter.abort(PluginMacrosAlarms.KEY_INDEX_COMPONENT_PROP_INFO_MISSING(prop)))
  }

  inline def getIsCollection[E <: Storable](inline expr: E => Any): Boolean = ${ getIsCollectionImpl[E]('expr) }

  def getIsCollectionImpl[E <: Storable: Type](expr: Expr[E => Any])(using Quotes): Expr[Boolean] = {
    import quotes.reflect.*
    Expr(isCollection(MacroTrees.body(expr.asTerm).tpe.widen))
  }

  def isCollection(using Quotes)(tpe: quotes.reflect.TypeRepr): Boolean = {
    import quotes.reflect.*
    // ImmutableArray[Byte] is not treated as a collection
    ((tpe <:< TypeRepr.of[Iterable[?]] && !(tpe =:= TypeRepr.of[ImmutableArray[Byte]])) || tpe <:< TypeRepr.of[Array[?]]) &&
    !(tpe <:< TypeRepr.of[Storable] ||
      tpe.dealias.classSymbol.exists(_.annotations.exists(_.tpe.typeSymbol.fullName == "optimus.platform.embeddable")))
  }
}

private[optimus] object MacroTrees {
  def body(using Quotes)(t: quotes.reflect.Term): quotes.reflect.Term = {
    import quotes.reflect.*
    t match {
      case Inlined(_, Nil, u) => body(u)
      case Block(Nil, u)      => body(u)
      case Lambda(_, b)       => body(b)
      case Typed(u, _)        => body(u)
      case u                  => u
    }
  }

  /** The name x of a function `_.x` */
  def selected(f: Expr[Any])(using Quotes): String = {
    import quotes.reflect.*
    body(f.asTerm) match {
      case Select(_, name)           => name
      case Apply(Select(_, name), _) => name
      case t                         => report.errorAndAbort("expected a function of the form _.property", t.pos)
    }
  }

  def enclosingClass(using Quotes): quotes.reflect.Symbol = {
    import quotes.reflect.*
    Iterator.iterate(Symbol.spliceOwner)(_.owner).find(s => s.isClassDef && !s.name.contains("$anon")).get
  }
}
