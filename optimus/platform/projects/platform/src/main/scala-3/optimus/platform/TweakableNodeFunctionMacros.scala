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
package optimus.platform

import scala.language.`3.4`
import optimus.platform.internal.OptimusReporter
import optimus.tools.scalacplugins.entity.reporter.CopyMethodAlarms.*

import scala.quoted.*

private[platform] trait TweakableNodeFunctionMethods[T] { self: TweakableNodeFunction[T] =>

  /**
   * Returns a TweakableNodeFunction for T#someField (*).
   *
   * Note: Tweaks to someField are achieved by calling T#copy(someField = x) and then tweaking the underlying. This
   * could have performance implications because a) deeply nested ofField usages could cause a significant amount of
   * copying for every tweak, and b) anything dependent on the underlying tweakable will be invalidated when any field
   * is tweaked (for example, fields on the same underlying node accessed via other TweakableNodeFunctions would also be
   * invalidated and recomputed when next accessed).
   *
   * In many cases, it may be more appropriate to just make T an @entity and someField a tweakable node.
   * TweakableNodeFunction#ofField is designed to reduce boilerplate in cases where that isn't possible.
   *
   * (*) More formally: If T is a case class (or other class with standard "copy" method) a f is a lambda of the form
   * "_.someField", returns a new TweakableNodeFunction where apply() returns "this.apply().someField", and where
   * tweakTo returns "this.tweakTo(this.apply().copy(someField = t))" (and if not, it fails to compile)
   */
  final inline def ofField[F](inline f: T => F): TweakableNodeFunction[F] = ${ TweakableNodeFunctionMacros.ofField[T, F]('{ this: TweakableNodeFunction[T] }, 'f) }
}

private[platform] trait TweakableNodeFunctionFactory {

  /**
   * Given a tweakable node t, returns a TweakableNodeFunction where apply() returns the value of t and tweakTo tweaks
   * t.
   *
   * Unlike TweakableNodeFunction#apply, this captures the node "by name", so it will respond to changes in the captured
   * expression. For example, if you write val t = TweakableNodeFunction.byName(foo.bar) and then tweak foo so that
   * foo.bar is now a different node, then t will point to that different node, not the original bar.
   */
  inline def byName[T](inline node: T): TweakableNodeFunction[T] = ${ TweakableNodeFunctionMacros.byName[T]('node) }
}

object TweakableNodeFunctionMacros {
  def ofField[T: Type, F: Type](self: Expr[TweakableNodeFunction[T]], f: Expr[T => F])(using Quotes): Expr[TweakableNodeFunction[F]] = {
    import quotes.reflect.*
    val field = optimus.platform.internal.MacroTrees.selected(f)
    val tpe = TypeRepr.of[T].dealias
    val copy = tpe.typeSymbol.declaredMethod("copy").headOption
      .getOrElse(OptimusReporter.abort(TWEAKABLE_NODE_FN_OF_FIELD_NO_COPY_METHOD(tpe.show)))
    val params = copy.paramSymss.flatten.filter(_.isTerm).map(_.name)
    if (!params.contains(field)) OptimusReporter.abort(TWEAKABLE_NODE_FN_OF_FIELD_NO_COPY_PARAM(field, tpe.show))
    def copied(t: Expr[T], x: Expr[F])(using Quotes): Expr[T] = {
      import quotes.reflect.*
      // Every parameter has the field as its default.
      val as = params.map(p => if (p == field) x.asTerm else Select.unique(t.asTerm, p))
      Select.overloaded(t.asTerm, "copy", TypeRepr.of[T].dealias.typeArgs, as).asExprOf[T]
    }
    val (name, copyWith) = (Expr(field), '{ (t: T, x: F) => ${ copied('t, 'x) } })
    '{ new TweakableNodeFunction.FieldProxy[T, F]($self, $name)($f, $copyWith) }
  }

  def byName[T: Type](node: Expr[T])(using Quotes): Expr[TweakableNodeFunction[T]] =
    '{ TweakableNodeFunction.apply[T](asNode(() => $node), asNode((x: T) => Tweaks.byValue($node := x))) }
}
