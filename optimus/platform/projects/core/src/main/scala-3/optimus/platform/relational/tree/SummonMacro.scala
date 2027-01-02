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
package optimus.platform.relational.tree
import scala.language.`3.4`
import scala.quoted.*

trait TypeInfoMaterializer {
  implicit inline def summon[T]: TypeInfo[T] = ${ SummonMacro.impl[T] }
}

object SummonMacro {
  import optimus.platform.relational.tree.{Signature => Sig}
  def impl[T: Type](using q: Quotes): Expr[TypeInfo[T]] = {
    import q.reflect.*

    val materializers = List(
      Symbol.requiredClass("optimus.platform.relational.tree.TypeInfoMaterializer").declaredMethod("summon")).flatten

    // user- or library-supplied instance, never this macro and never the val being defined
    def existing(t: TypeRepr): Option[Expr[TypeInfo[?]]] = t.asType match {
      case '[x] =>
        def owners(s: Symbol): List[Symbol] = if (s.isNoSymbol) Nil else s :: owners(s.maybeOwner)
        val enclosing = owners(Symbol.spliceOwner).takeWhile(!_.isClassDef).filter(s => s.isTerm)
        Implicits.searchIgnoring(TypeRepr.of[TypeInfo[x]])((materializers ++ enclosing)*) match {
          case s: ImplicitSearchSuccess => Some(s.tree.asExprOf[TypeInfo[?]])
          case _                        => None
        }
    }

    def classOfT(t: TypeRepr): Expr[Class[?]] = {
      val u = t match { case ByNameType(_) => TypeRepr.of[Function0[Any]]; case o => o }
      Literal(ClassOfConstant(u)).asExprOf[Class[?]]
    }

    def isAbstract(t: TypeRepr) = { val s = t.dealias.typeSymbol; s.isTypeParam || (s.isAbstractType && !s.isClassDef) }

    def javaType(t: TypeRepr): Expr[java.lang.reflect.Type] = t.dealias match {
      case a if a =:= TypeRepr.of[Any] => classOfT(a)
      case AnnotatedType(u, _)         => javaType(u)
      case ByNameType(u)               => javaType(u)
      case TypeBounds(_, hi)           => javaType(hi)
      case AndType(l, r)               => '{ TypeInfoRefinedType(List(${ javaType(l) }, ${ javaType(r) })) }
      case Refinement(p, _, _)         => '{ TypeInfoRefinedType(List(${ javaType(p) })) }
      case a @ AppliedType(_, args) if !(a <:< TypeRepr.of[Array[?]]) =>
        '{ TypeInfoParameterizedType(${ Expr.ofList(args.map(javaType)) }, ${ classOfT(a) }) }
      case a @ AppliedType(_, args) =>
        '{ TypeInfoParameterizedType(${ Expr.ofList(args.map(javaType)) }, ${ classOfT(a) }) }
      case s: TermRef => javaType(s.widen)
      case o          => classOfT(o)
    }

    // peel refinements: (nominal parents, structural members outermost last)
    def split(t: TypeRepr): (List[TypeRepr], List[(String, TypeRepr)]) = t.dealias match {
      case Refinement(p, n, info) => val (ts, ms) = split(p); (ts, ms :+ (n -> info))
      case AndType(l, r)          => val (a, b) = split(l); val (c, d) = split(r); (a ++ c, b ++ d)
      case AnnotatedType(u, _)    => split(u)
      case o                      => (List(o), Nil)
    }

    def signature(n: String, info: TypeRepr): Expr[Sig] = {
      def loop(i: TypeRepr, acc: List[TypeRepr]): (List[TypeRepr], TypeRepr) = i match {
        case MethodType(_, ps, r) => loop(r, acc ++ ps)
        case PolyType(_, _, r)    => loop(r, acc)
        case ByNameType(r)        => (acc, r)
        case r                    => (acc, r)
      }
      val (ps, r) = loop(info, Nil)
      '{ Sig(${ Expr(n) }, ${ classOfT(r) }, ${ Expr.ofList(ps.map(classOfT)) }, ${ javaType(r) }) }
    }

    def ctorParams(t: TypeRepr): Expr[List[(String, Class[?])]] = {
      val cls = t.classSymbol
      val ps = cls.toList.map(_.primaryConstructor).filterNot(c => c.isNoSymbol || c.flags.is(Flags.JavaDefined) && c.flags.is(Flags.Private)).flatMap { c =>
        c.paramSymss.filterNot(_.exists(_.isType)).flatten.map { p =>
          val raw = p.tree match { case v: ValDef => v.tpt.tpe }
          (p.name, raw)
        }
      }
      Expr.ofList(ps.map { case (n, pt) => '{ (${ Expr(n) }, ${ classOfT(pt) }) } })
    }

    def get(t: TypeRepr): Expr[TypeInfo[?]] = existing(t).getOrElse(build(t))
    def any(e: Expr[TypeInfo[?]]): Expr[TypeInfo[Any]] = '{ $e.asInstanceOf[TypeInfo[Any]] }

    // the intersection underneath zero or more refinements (isInstanceOf cannot test quotes types: they are abstract)
    def andCore(t: TypeRepr): Option[(TypeRepr, TypeRepr)] = t.dealias match {
      case Refinement(p, _, _) => andCore(p)
      case AndType(l, r)       => Some((l, r))
      case _                   => None
    }
    def hkArity(t: TypeRepr): Int = t.dealias match {
      case TypeLambda(ns, _, _) => ns.size
      case AppliedType(_, _)    => 0
      case r                    => r.typeSymbol.declaredTypes.count(_.isTypeParam)
    }
    def isRefinement(t: TypeRepr) = t.dealias match { case Refinement(_, _, _) => true; case _ => false }

    def build(t: TypeRepr): Expr[TypeInfo[?]] = {
      if (isAbstract(t))
        report.errorAndAbort(s"Can't create GenericTypeInfo from type ${t.show} because it's an abstract type")
      t match {
        case AndType(l, r) => '{ TypeInfo.intersect(${ any(get(l)) }, ${ any(get(r)) }) }
        case Refinement(p, _, _) if andCore(p).nonEmpty =>
          // 2.13 sees one RefinedType(parents, decls): peel the first parent, keep decls with the rest
          def reapply(base: TypeRepr, r: TypeRepr): TypeRepr = r match {
            case Refinement(q, n, i) if isRefinement(q) => Refinement(reapply(base, q), n, i)
            case Refinement(_, n, i)                                    => Refinement(base, n, i)
          }
          val (l, r) = andCore(p).get
          '{ TypeInfo.intersect(${ any(get(l)) }, ${ any(get(reapply(r, t))) }) }
        case _ =>
          val targs: List[Expr[TypeInfo[?]]] = t match {
            // 2.13 leaves out the arguments of a type that has wildcards
            case AppliedType(_, args) if args.exists { case TypeBounds(_, _) => true; case _ => false } => Nil
            case AppliedType(_, args) => args.map {
                case tl if hkArity(tl) > 0 =>
                  val c = tl.dealias match { case TypeLambda(_, _, r) => r; case o => o }
                  '{ TypeInfo.javaTypeInfo(${ classOfT(c) }.asInstanceOf[Class[Any]]).copy(typeParams = List.fill(${ Expr(hkArity(tl)) })(TypeInfo.noInfo)) }
                case a => get(a)
              }
            case _ => Nil
          }
          val (parents, members) = split(t)
          val nominal = parents.filterNot(p => p =:= TypeRepr.of[Any] || p.typeSymbol == defn.ObjectClass)
          val structural = members.filter { case (n, _) => parents.forall(_.typeSymbol.memberMethod(n).isEmpty) &&
            parents.forall(_.typeSymbol.fieldMember(n).isNoSymbol) }
          val cs = Expr.ofList(nominal.map(classOfT))
          // refinements have no constructor of their own
          val ps = if (members.nonEmpty) '{ Nil } else ctorParams(t)
          if (structural.isEmpty) '{ TypeInfo.createTypeInfo[Any]($cs, $ps, ${ Expr.ofList(targs) }) }
          else '{ TypeInfo.createNormalized[Any]($cs, ${ Expr.ofList(structural.map(signature)) }, $ps, ${ Expr.ofList(targs) }) }
      }
    }
    val e = get(TypeRepr.of[T])
    '{ $e.asInstanceOf[TypeInfo[T]] }
  }
}
