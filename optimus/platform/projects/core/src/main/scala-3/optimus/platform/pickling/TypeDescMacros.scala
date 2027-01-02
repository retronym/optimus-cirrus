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

import scala.language.`3.4`

import scala.quoted.*
import scala.reflect.NameTransformer

trait TypeDescOfMacros {
  implicit inline def materialize[T]: TypeDescOf[T] = ${ TypeDescMacros.materialize[T] }
}

/** Writes the descriptor that [[TypeDesc.of]] would make. */
object TypeDescMacros {
  def materialize[T: Type](using Quotes): Expr[TypeDescOf[T]] = '{ new TypeDescOf[T](${ of[T] }) }

  private def of[T: Type](using Quotes): Expr[TypeDesc] = {
    import quotes.reflect.*
    val root = TypeRepr.of[T]
    val enumeration = TypeRepr.of[Enumeration]
    val enumValue = TypeRepr.of[Enumeration#Value]
    val anyVal = TypeRepr.of[AnyVal].typeSymbol
    val unit = TypeRepr.of[Unit].typeSymbol
    val array = TypeRepr.of[Array].typeSymbol

    def classOfExpr(t: TypeRepr): Expr[Class[?]] = Literal(ClassOfConstant(t)).asExprOf[Class[?]]

    // The name that 2.13 gives to the class, because names are stored
    def nameOf(symbol: Symbol): String = {
      def plain(s: Symbol) = s.name.stripSuffix("$")
      def isPackageObject(s: Symbol) = s.flags.is(Flags.Module) && s.owner.isPackageDef &&
        (plain(s) == "package" || plain(s).endsWith("$package"))
      def path(s: Symbol): List[String] =
        if (s.isNoSymbol || s == defn.RootClass || s == defn.EmptyPackageClass) Nil
        else if (s.isPackageDef) s.fullName.split('.').toList
        else if (!s.isClassDef || isPackageObject(s)) path(s.owner)
        else path(s.owner) :+ plain(s)
      path(symbol).map(NameTransformer.encode).mkString(".")
    }

    def isValueClass(s: Symbol) =
      s.isClassDef && s != anyVal && s.typeRef.baseClasses.contains(anyVal) &&
        !defn.ScalaPrimitiveValueClasses.contains(s)

    def parentsOf(t: TypeRepr): List[TypeRepr] = t.dealias match {
      case AndType(a, b)       => parentsOf(a) ++ parentsOf(b)
      case Refinement(p, _, _) => parentsOf(p)
      case p                   => p :: Nil
    }

    def isIntersection(t: TypeRepr): Boolean = t match {
      case AndType(_, _) | Refinement(_, _, _) => true
      case _                                   => false
    }

    // The parent that 2.13 erases an intersection to
    def dominator(parents: List[TypeRepr]): TypeRepr = {
      val own = parents.filter(p =>
        !parents.exists(q => q.typeSymbol != p.typeSymbol && q.baseClasses.contains(p.typeSymbol)))
      own.find(p => p.typeSymbol.isClassDef && !p.typeSymbol.flags.is(Flags.Trait)).getOrElse(own.head)
    }

    // The class that 2.13 erases a type to
    def erasure(t: TypeRepr): Symbol = t.dealias match {
      case p if isIntersection(p)    => erasure(dominator(parentsOf(p)))
      case TypeBounds(_, high)       => erasure(high)
      case p if isValueClass(p.typeSymbol) =>
        val wrapped = p.typeSymbol.declaredFields.find(_.flags.is(Flags.ParamAccessor))
        wrapped.fold(p.typeSymbol)(f => erasure(p.memberType(f).widen))
      case p if p.typeSymbol == defn.AnyClass || p.typeSymbol == anyVal => defn.ObjectClass
      case p if p.typeSymbol == unit => Symbol.requiredClass("scala.runtime.BoxedUnit")
      case p if !p.typeSymbol.isClassDef => p.classSymbol.getOrElse(defn.ObjectClass)
      case p                             => p.typeSymbol
    }

    def desc(
        cls: TypeRepr,
        name: String,
        args: List[Expr[TypeDesc]],
        form: Option[Expr[TypeDesc.Form]]): Expr[TypeDesc] = {
      val (c, n) = (classOfExpr(cls), Expr(name))
      if (args.isEmpty && form.isEmpty) '{ TypeDesc($c, $n) }
      else '{ TypeDesc($c, $n, ${ Expr.ofList(args) }, ${ form.getOrElse('{ TypeDesc.Plain }) }) }
    }

    // A type parameter, or an abstract type member, means nothing at run time without a descriptor or tag for it
    def fromScope(t: TypeRepr): Expr[TypeDesc] = t.asType match {
      case '[t0] =>
        val known = if (t =:= root) None else Expr.summon[TypeDescOf[t0]].map(d => '{ $d.desc })
        known
          .orElse(Expr.summon[optimus.reflect.universe.TypeTag[t0]].map(tag => '{ TypeDesc.of($tag.tpe) }))
          .getOrElse(report.errorAndAbort(s"No TypeDesc or TypeTag available for ${t.show}"))
    }

    def formOf(t: TypeRepr): Option[Expr[TypeDesc.Form]] = t match {
      case TypeRef(prefix, _) if t <:< enumValue && prefix <:< enumeration =>
        val owner = prefix.widen
        Some('{ TypeDesc.EnumValue(${ desc(owner, nameOf(owner.typeSymbol), Nil, None) }) })
      case _ if isValueClass(t.typeSymbol) => Some('{ TypeDesc.ValueClass(${ Expr(nameOf(erasure(t))) }) })
      case _ if t.typeArgs.exists { case TypeBounds(_, _) => true; case _ => false } => Some('{ TypeDesc.Existential })
      case _ => None
    }

    def describe(tpe: TypeRepr): Expr[TypeDesc] = tpe.dealias match {
      case t if isIntersection(t) =>
        val parents = parentsOf(t)
        if (parents.exists(p => !p.typeSymbol.isClassDef)) fromScope(t)
        else {
          val erased = dominator(parents)
          val form = '{ TypeDesc.Intersection(${ Expr.ofList(parents.map(describe)) }) }
          desc(erased, nameOf(erasure(erased)), Nil, Some(form))
        }
      case TypeBounds(low, high)          => '{ TypeDesc.wildcard(${ describe(low) }, ${ describe(high) }) }
      case t if t =:= TypeRepr.of[Nothing] => '{ TypeDesc.Nothing }
      case t if t =:= TypeRepr.of[Null]    => '{ TypeDesc.Null }
      case t: TermRef                      => describe(t.widenTermRefByName)
      case t =>
        val symbol = t.typeSymbol
        if (!symbol.isClassDef) fromScope(t)
        else if (symbol == defn.AnyClass || symbol == anyVal) desc(TypeRepr.of[Object], nameOf(symbol), Nil, None)
        else if (symbol == array && t.typeArgs.nonEmpty) '{ TypeDesc.array(${ describe(t.typeArgs.head) }) }
        else desc(t, nameOf(symbol), t.typeArgs.map(describe), formOf(t))
    }

    describe(root)
  }
}
