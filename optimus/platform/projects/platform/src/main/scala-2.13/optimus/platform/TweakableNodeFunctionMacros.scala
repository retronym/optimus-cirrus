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

import optimus.platform.internal.WithOptimusMacroReporter
import optimus.utils.MacroUtils.splice

import scala.language.experimental.macros
import scala.reflect.macros.blackbox.Context

private[platform] trait TweakableNodeFunctionMethods[T] {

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
  final def ofField[F](f: T => F): TweakableNodeFunction[F] = macro TweakableNodeFunctionMacros.ofField[T, F]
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
  def byName[T](node: T): TweakableNodeFunction[T] = macro TweakableNodeFunctionMacros.byNameTweakableNodeFunction[T]
}

class TweakableNodeFunctionMacros(val c: Context) extends ByNameMacros with WithOptimusMacroReporter {
  import c.universe._
  import optimus.tools.scalacplugins.entity.reporter.CopyMethodAlarms._

  private def FieldProxyCls = c.symbolOf[TweakableNodeFunction.FieldProxy[_, _]]

  def ofField[T: c.WeakTypeTag, F: c.WeakTypeTag](f: Tree): Tree = {
    val tTpe = c.weakTypeTag[T]
    val field = f match {
      case q"_.$fld" => fld
      case _         => abort(TWEAKABLE_NODE_FN_OF_FIELD_WRONG_LAMBDA, c.enclosingPosition, f)
    }

    // integrity checks (just to produce better error messages)
    val copyMethod = tTpe.tpe.decl(TermName("copy"))
    if (!copyMethod.isMethod) abort(TWEAKABLE_NODE_FN_OF_FIELD_NO_COPY_METHOD, c.enclosingPosition, tTpe.tpe)

    if (!copyMethod.asMethod.paramLists.exists(_.exists(_.name == field)))
      abort(TWEAKABLE_NODE_FN_OF_FIELD_NO_COPY_PARAM, c.enclosingPosition, field, tTpe.tpe)

    val nameStr = Literal(Constant(field.toString))
    val proxy =
      q"""new $FieldProxyCls(${splice(c)(c.prefix.tree)}, $nameStr)(
                { (t: $tTpe) => t.$field },
                { (t: $tTpe, x: ${c.weakTypeTag[F]}) => t.copy($field = x) })"""
    proxy
  }
}

trait ByNameMacros {
  protected val c: Context
  import c.universe._

  private def TweakableNodeFunctionCompanion = c.symbolOf[TweakableNodeFunction.type].asClass.module
  private def TweaksCls = c.symbolOf[Tweaks.type].asClass.module
  private def asNode = q"_root_.optimus.platform.asNode"

  def byNameTweakableNodeFunction[T: c.WeakTypeTag](node: c.Tree): Tree = {
    q"""$TweakableNodeFunctionCompanion.apply( $asNode { () => ${splice(c)(node)} },
        $asNode { (x: ${c.weakTypeTag[T]}) => $TweaksCls.byValue(${splice(c)(node)} := x) })"""
  }

}
