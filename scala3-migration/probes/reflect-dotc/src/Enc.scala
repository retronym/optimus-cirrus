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
package optimus.reflect

import dotty.tools.dotc.core.{Types as dt, Symbols as ds}
import dotty.tools.dotc.core.Contexts.Context
import dotty.tools.dotc.core.Symbols.{defn, toDenot}
import dotty.tools.dotc.core.Decorators.{toTermName, toTypeName}
import scala.quoted.*

/** A type captured at compile time. It is looked up in TASTy only when used. */
enum Enc:
  case Pkg(name: String)
  case Sel(pre: Enc, name: String, module: Boolean)
  case TermSel(pre: Enc, name: String)
  case App(tycon: Enc, args: List[Enc])
  case And(a: Enc, b: Enc)
  case Or(a: Enc, b: Enc)
  case Wild(lo: Enc, hi: Enc)
  case Lam(names: List[String], bounds: List[Enc], body: Enc)
  case Param(level: Int, index: Int)
  case RefineTerm(parent: Enc, name: String, stable: Boolean, info: Enc)
  case RefineType(parent: Enc, name: String, bounds: Enc)
  case Meth(names: List[String], params: List[Enc], result: Enc)
  case Free(name: String, lo: Enc, hi: Enc)
  case Splice(tag: universe.WeakTypeTag[?])
  case Bottom

  def resolve(using Context): dt.Type = tpe(Nil)
  private def tpe(env: List[dt.HKTypeLambda])(using Context): dt.Type = this match
    case Bottom => defn.NothingType
    case App(f, as) => f.tpe(env).appliedTo(as.map { case Wild(l, h) => dt.TypeBounds(l.tpe(env), h.tpe(env)); case a => a.tpe(env) })
    case And(a, b) => dt.AndType(a.tpe(env), b.tpe(env))
    case Or(a, b) => dt.OrType(a.tpe(env), b.tpe(env), soft = false)
    case Sel(p, n, m) => if m then p.prefix(env).select(p.prefix(env).member(n.toTermName).symbol.moduleClass) else p.prefix(env).select(n.toTypeName)
    case TermSel(p, n) => p.prefix(env).select(n.toTermName)
    case Lam(ns, bs, b) => dt.HKTypeLambda(ns.map(_.toTypeName))(l => bs.map(_.bounds(l :: env)), l => b.tpe(l :: env))
    case Param(l, i) => env(l).paramRefs(i)
    case RefineTerm(p, n, s, i) => dt.RefinedType(p.tpe(env), n.toTermName, i match { case m if m.isInstanceOf[Meth] => m.tpe(env); case i if s => i.tpe(env); case i => dt.ExprType(i.tpe(env)) })
    case RefineType(p, n, b) => dt.RefinedType(p.tpe(env), n.toTypeName, b.bounds(env))
    case Meth(ns, ps, r) => dt.MethodType(ns.map(_.toTermName))(_ => ps.map(_.tpe(env)), _ => r.tpe(env))
    case Free(_, _, h) => h.tpe(env)
    case Splice(t) => t.tpe.proper.get
    case Wild(_, _) | Pkg(_) => throw new IllegalArgumentException(toString)
  private def bounds(env: List[dt.HKTypeLambda])(using Context): dt.TypeBounds = this match
    case Wild(l, h) => dt.TypeBounds(l.tpe(env), h.tpe(env))
    case a => dt.TypeAlias(a.tpe(env))
  private def prefix(env: List[dt.HKTypeLambda])(using Context): dt.Type = this match
    case Pkg(n) => if n == "<empty>" then defn.EmptyPackageVal.termRef else ds.requiredPackage(n).termRef
    case o => o.tpe(env)

object TagMacro:
  def currentMirror(using Quotes): Expr[universe.Mirror] =
    import quotes.reflect.*
    val caller = Iterator.iterate(Symbol.spliceOwner)(_.owner).find(_.isClassDef).get
    val cls = Literal(ClassOfConstant(caller.typeRef)).asExprOf[Class[?]]
    '{ universe.runtimeMirror($cls.getClassLoader) }
  def impl[T: Type](using Quotes): Expr[universe.TypeTag[T]] = '{ universe.TypeTag.fromEnc[T](${ encode[T](false) }) }
  def weak[T: Type](using Quotes): Expr[universe.WeakTypeTag[T]] = '{ universe.WeakTypeTag.fromEnc[T](${ encode[T](true) }) }
  private def encode[T: Type](isWeak: Boolean)(using Quotes): Expr[Enc] =
    import quotes.reflect.*
    def static(s: Symbol): Expr[Enc] =
      if s.isPackageDef then '{ Enc.Pkg(${ Expr(s.fullName) }) }
      else if s.isClassDef && s.flags.is(Flags.Module) then '{ Enc.TermSel(${ static(s.owner) }, ${ Expr(s.name.stripSuffix("$")) }) }
      else if s.isClassDef then '{ Enc.Sel(${ static(s.owner) }, ${ Expr(s.name) }, false) }
      else report.errorAndAbort(s"No TypeTag for local type ${s.name}")
    def isStatic(s: Symbol): Boolean = s.isPackageDef || s.isClassDef && isStatic(s.owner)
    def pre(t: TypeRepr, s: Symbol, env: List[TypeRepr]): Expr[Enc] = t match
      case NoPrefix() => report.errorAndAbort(s"No TypeTag for local type ${s.name}")
      // An inherited member belongs to the class it is reached through. A local class can't be named, so there it stays with its owner.
      case ThisType(c) => static(if isStatic(c.typeSymbol) then c.typeSymbol else s.owner)
      case t => enc(t, env)
    // The type parameter of a method is not a member of anything.
    def bounds(t: TypeRef): TypeRepr = t.qualifier match
      case NoPrefix() => t.typeSymbol.tree match
        case TypeDef(_, b: TypeTree) => b.tpe
        case TypeDef(_, b: TypeBoundsTree) => b.tpe
      case q => q.memberType(t.typeSymbol)
    // A type parameter means nothing at run time without a tag for it.
    def param(t: TypeRef, env: List[TypeRepr]): Expr[Enc] =
      val tag = if t =:= TypeRepr.of[T] then None else t.asType match { case '[t0] => Expr.summon[universe.TypeTag[t0]] }
      tag match
        case Some(e) => '{ Enc.Splice($e) }
        case None if isWeak => bounds(t) match
          case TypeBounds(l, h) => '{ Enc.Free(${ Expr(t.name) }, ${ enc(l, env) }, ${ enc(h, env) }) }
          case _ => '{ Enc.Free(${ Expr(t.name) }, Enc.Bottom, ${ enc(TypeRepr.of[Any], env) }) }
        case None => report.errorAndAbort(s"No TypeTag available for ${t.show}")
    def list(ts: List[TypeRepr], env: List[TypeRepr]): Expr[List[Enc]] = Expr.ofList(ts.map(enc(_, env)))
    def enc(t: TypeRepr, env: List[TypeRepr]): Expr[Enc] = t match
      case ParamRef(b, i) if env.contains(b) => '{ Enc.Param(${ Expr(env.indexOf(b)) }, ${ Expr(i) }) }
      case TypeBounds(l, h) => '{ Enc.Wild(${ enc(l, env) }, ${ enc(h, env) }) }
      case l @ TypeLambda(ns, bs, b) => '{ Enc.Lam(${ Expr(ns) }, ${ list(bs, l :: env) }, ${ enc(b, l :: env) }) }
      case MethodType(ns, ps, r) => '{ Enc.Meth(${ Expr(ns) }, ${ list(ps, env) }, ${ enc(r, env) }) }
      case ByNameType(u) => enc(u, env)
      case t if t =:= TypeRepr.of[Nothing] => '{ Enc.Bottom }
      case t: TermRef => if t.termSymbol.isPackageDef then '{ Enc.Pkg(${ Expr(t.termSymbol.fullName) }) } else '{ Enc.TermSel(${ pre(t.qualifier, t.termSymbol, env) }, ${ Expr(t.name) }) }
      case t: TypeRef if t.typeSymbol.isPackageDef => '{ Enc.Pkg(${ Expr(t.typeSymbol.fullName) }) }
      case t: TypeRef if t.typeSymbol.isTypeParam => param(t, env)
      case t: TypeRef => '{ Enc.Sel(${ pre(t.qualifier, t.typeSymbol, env) }, ${ Expr(t.name.stripSuffix("$")) }, ${ Expr(t.typeSymbol.flags.is(Flags.Module)) }) }
      case AppliedType(f, as) => '{ Enc.App(${ enc(f, env) }, ${ list(as, env) }) }
      case AndType(a, b) => '{ Enc.And(${ enc(a, env) }, ${ enc(b, env) }) }
      case OrType(a, b) => '{ Enc.Or(${ enc(a, env) }, ${ enc(b, env) }) }
      case Refinement(p, n, b: TypeBounds) => '{ Enc.RefineType(${ enc(p, env) }, ${ Expr(n) }, ${ enc(b, env) }) }
      case Refinement(p, n, i) => '{ Enc.RefineTerm(${ enc(p, env) }, ${ Expr(n) }, ${ Expr(!i.isInstanceOf[ByNameType] && !i.isInstanceOf[MethodType]) }, ${ enc(i, env) }) }
      case AnnotatedType(u, _) => enc(u, env)
      case ThisType(u) => enc(u, env)
      case t: ConstantType => enc(t.widen, env)
      case t => report.errorAndAbort(s"No TypeTag for ${t.show}")
    enc(TypeRepr.of[T], Nil)
