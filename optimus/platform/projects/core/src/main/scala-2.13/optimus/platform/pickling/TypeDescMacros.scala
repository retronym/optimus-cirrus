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
package optimus.platform.pickling

import scala.language.experimental.macros
import scala.reflect.macros.blackbox

trait TypeDescOfMacros {
  implicit def materialize[T]: TypeDescOf[T] = macro TypeDescMacros.materialize[T]
}

/** Writes the descriptor that [[TypeDesc.of]] would make. */
class TypeDescMacros(val c: blackbox.Context) {
  import c.universe._

  private val Desc = q"_root_.optimus.platform.pickling.TypeDesc"
  private val enumeration = typeOf[Enumeration]
  private val enumValue = typeOf[Enumeration#Value]

  def materialize[T: WeakTypeTag]: Tree = {
    val tpe = weakTypeOf[T]
    q"new _root_.optimus.platform.pickling.TypeDescOf[$tpe](${new Describe(tpe)(tpe)})"
  }

  private class Describe(root: Type) {
    def apply(tpe: Type): Tree = describe(tpe, Nil, plain = q"$Desc.Plain")

    private def describe(tpe: Type, within: List[Symbol], plain: Tree): Tree = tpe.dealias match {
      case RefinedType(parents, _) if parents.exists(p => isAbstract(p.dealias.typeSymbol)) => fromScope(tpe)
      case t @ RefinedType(parents, _) =>
        val descs = parents.map(describe(_, within, q"$Desc.Plain"))
        desc(t.erasure, t.erasure.typeSymbol, Nil, q"$Desc.Intersection(${list(descs)})")
      case ExistentialType(_, underlying) => describe(underlying, within, plain = q"$Desc.Existential")
      case t =>
        val symbol = t.typeSymbol
        symbol.info match {
          case _ if isAbstract(symbol)                          => fromScope(t)
          case TypeBounds(_, high) if within.contains(symbol) => q"""$Desc(${classOfTree(high.erasure)}, "_")"""
          case TypeBounds(low, high) =>
            def bound(b: Type) = describe(b, symbol :: within, q"$Desc.Plain")
            q"$Desc.wildcard(${bound(low)}, ${bound(high)})"
          case _ if symbol == definitions.NothingClass => q"$Desc.Nothing"
          case _ if symbol == definitions.NullClass    => q"$Desc.Null"
          case _ if symbol == definitions.AnyClass || symbol == definitions.AnyValClass =>
            desc(definitions.ObjectTpe, symbol, Nil, q"$Desc.Plain")
          case _ =>
            val args = t.typeArgs.map(describe(_, within, q"$Desc.Plain"))
            if (symbol == definitions.ArrayClass && args.nonEmpty) q"$Desc.array(${args.head})"
            else desc(t, symbol, args, formOf(t, plain))
        }
    }

    private def formOf(tpe: Type, plain: Tree): Tree = tpe match {
      case TypeRef(prefix, _, _) if tpe <:< enumValue && prefix <:< enumeration =>
        q"$Desc.EnumValue(${desc(prefix.widen, prefix.typeSymbol, Nil, q"$Desc.Plain")})"
      case _ if tpe.typeSymbol.isClass && tpe.typeSymbol.asClass.isDerivedValueClass =>
        q"$Desc.ValueClass(${tpe.erasure.typeSymbol.fullName})"
      case _ => plain
    }

    // A type parameter, or an abstract type member, means nothing at run time without a descriptor or tag for it
    private def isAbstract(symbol: Symbol): Boolean =
      symbol.isType && !symbol.isClass && !symbol.asType.isExistential && symbol.info.isInstanceOf[TypeBounds]

    private def fromScope(tpe: Type): Tree = {
      def search(tree: Tree): Option[Tree] =
        Some(c.inferImplicitValue(c.typecheck(tree, c.TYPEmode).tpe, silent = true)).filter(_.nonEmpty)
      val known = if (tpe =:= root) None else search(tq"_root_.optimus.platform.pickling.TypeDescOf[$tpe]")
      known
        .map(d => q"$d.desc")
        .orElse(search(tq"_root_.optimus.reflect.universe.TypeTag[$tpe]").map(t => q"$Desc.of($t.tpe)"))
        .getOrElse(c.abort(c.enclosingPosition, s"No TypeDesc or TypeTag available for $tpe"))
    }
  }

  private def classOfTree(tpe: Type): Tree = Literal(Constant(tpe))
  private def list(trees: List[Tree]): Tree = q"_root_.scala.List(..$trees)"
  private def desc(cls: Type, symbol: Symbol, args: List[Tree], form: Tree): Tree =
    if (args.isEmpty && form.equalsStructure(q"$Desc.Plain")) q"$Desc(${classOfTree(cls)}, ${symbol.fullName})"
    else q"$Desc(${classOfTree(cls)}, ${symbol.fullName}, ${list(args)}, $form)"
}
