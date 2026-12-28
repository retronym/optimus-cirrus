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
package optimus.platform.relational

import optimus.platform._
import optimus.platform.relational.tree._
import scala.language.`3.4`
import scala.quoted.*
import scala.util.Try

/** What the inline definitions in Query expand to. Anything that needs no tree is written there directly, on QueryOps. */
object QM {
  inline def lambda1[T, U](inline f: T => U): Lambda1[T, U] = ${ lambda1Impl[T, U]('f) }
  /** For lambdas whose anonymous classes need equality by value. */
  inline def rowLambda1[T, U](inline f: T => U): Lambda1[T, U] = ${ rowLambda1Impl[T, U]('f) }
  /** For operators that no provider translates. */
  inline def clientLambda1[T, U](inline f: T => U): Lambda1[T, U] = Lambda1.create[T, U](f, None)
  inline def clientRowLambda1[T, U](inline f: T => U): Lambda1[T, U] = ${ clientRowLambda1Impl[T, U]('f) }
  inline def clientLambda2[T, U, S](inline f: (T, U) => S): Lambda2[T, U, S] = Lambda2.create[T, U, S](f, None)
  inline def assertNotFinal[T]: Unit = ${ assertNotFinalImpl[T] }

  private def reified(f: Expr[Any])(using Quotes): Expr[Option[() => Try[LambdaElement]]] = LambdaReifier3.reifyOption(f) match {
    case Some(t) => '{ Some(() => Try(PostMacroRewriter.rewrite($t))) }
    case None    => '{ None }
  }
  def lambda1Impl[T: Type, U: Type](f: Expr[T => U])(using Quotes): Expr[Lambda1[T, U]] = '{ Lambda1.create[T, U]($f, ${ reified(f) }) }
  def rowLambda1Impl[T: Type, U: Type](f: Expr[T => U])(using Quotes): Expr[Lambda1[T, U]] = '{ Lambda1.create[T, U](${ RowEquality.add(f) }, ${ reified(f) }) }
  def clientRowLambda1Impl[T: Type, U: Type](f: Expr[T => U])(using Quotes): Expr[Lambda1[T, U]] = '{ Lambda1.create[T, U](${ RowEquality.add(f) }, None) }
  def reifyLambda[T: Type](f: Expr[T])(using Quotes): Expr[Option[LambdaElement]] = LambdaReifier3.reifyOption(f) match {
    case Some(t) => '{ Try($t).toOption }
    case None    => '{ None }
  }

  def assertNotFinalImpl[T: Type](using Quotes): Expr[Unit] = {
    import quotes.reflect.*
    val s = TypeRepr.of[T].typeSymbol
    if (s.isClassDef && s.flags.is(Flags.Final)) report.error(s"priql macro creates illegal inheritance from final class ${s.name}")
    '{ () }
  }

  def map[T: Type, U: Type](q: Expr[Query[T]], f: Expr[T => U], t: Expr[TypeInfo[U]], pos: Expr[MethodPosition])(using Quotes): Expr[Query[U]] = {
    import quotes.reflect.*
    def redundant(t: Term): Boolean = t match {
      case Inlined(_, Nil, b)            => redundant(b)
      case Block(Nil, b)                 => redundant(b)
      case Lambda(List(p), body: Ident)  => body.symbol == p.symbol
      case _                             => false
    }
    if (redundant(f.asTerm)) '{ $q.asInstanceOf[Query[U]] }
    else '{ QueryOps[T]($q).map[U](${ rowLambda1Impl[T, U](f) })($t, $pos) }
  }

  /** Also gives each side of `l.a == r.b && ...` its own key function, for a hash join. */
  def on[L: Type, R: Type](q: Expr[JoinQuery[L, R]], f: Expr[(L, R) => Boolean])(using Quotes): Expr[JoinQuery[L, R]] = {
    import quotes.reflect.*
    val lam = reified(f)
    def plain = '{ JoinQueryOps[L, R]($q).on(Lambda2.create[L, R, Boolean]($f, $lam), None, None) }
    def strip(t: Term): Term = t match { case Inlined(_, Nil, b) => strip(b); case Block(Nil, b) => strip(b); case _ => t }
    strip(f.asTerm) match {
      case Lambda(List(p1, p2), body) =>
        def split(t: Term): List[Term] = strip(t) match { case Apply(Select(l, "&&"), List(r)) => split(l) ++ split(r); case o => List(o) }
        def refs(t: Term): Set[Symbol] = new TreeAccumulator[Set[Symbol]] {
          def foldTree(s: Set[Symbol], t: Tree)(o: Symbol) = t match {
            case i: Ident if i.symbol == p1.symbol || i.symbol == p2.symbol => s + i.symbol
            case _ => foldOverTree(s, t)(o)
          }
        }.foldTree(Set.empty, t)(Symbol.spliceOwner)
        val yes = Literal(BooleanConstant(true))
        val keys = split(body).map { c => refs(c) match {
          case s if s.size == 2 => c match {
              case Apply(Select(l, "==" | "==="), List(r)) if refs(l).size == 1 && refs(r).size == 1 => Some(if (refs(l)(p1.symbol)) (l, r) else (r, l))
              case _ => None
            }
          case s if s(p1.symbol) => Some((c, yes))
          case _                 => Some((yes, c))
        } }
        if (keys.exists(_.isEmpty)) plain
        else {
          def key[X: Type](p: ValDef, parts: List[Term]): Expr[Lambda1[X, MultiKey]] = {
            val fn = '{ (x: X) => ${
              def arg = '{ x }.asTerm
              val items = parts.map(part => new TreeMap { override def transformTerm(t: Term)(o: Symbol) = t match {
                case i: Ident if i.symbol == p.symbol => arg
                case _ => super.transformTerm(t)(o)
              } }.transformTerm(part)(Symbol.spliceOwner).changeOwner(Symbol.spliceOwner).asExprOf[Any])
              '{ new MultiKey(Array[Any](${ Varargs(items) }*)) }
            } }
            '{ Lambda1.create[X, MultiKey]($fn, None) }
          }
          '{ JoinQueryOps[L, R]($q).on(Lambda2[L, R, Boolean](None, None, $lam), Some(${ key[L](p1, keys.map(_.get._1)) }), Some(${ key[R](p2, keys.map(_.get._2)) })) }
        }
      case _ => plain
    }
  }
}

/** Port of QueryMacros.rewriteAnonClassDef: rows made by `new { val a = .. }` compare by value. */
object RowEquality {
  def add[F: Type](f: Expr[F])(using Quotes): Expr[F] = {
    import quotes.reflect.*
    val anyRef = defn.ObjectClass; val product = Symbol.requiredClass("scala.Product")
    val entity = TypeRepr.of[optimus.platform.storable.Entity]
    def rewrite(cls: ClassDef): ClassDef = {
      val c = cls.symbol; val self = This(c)
      def nullary(m: Symbol) = m.paramSymss.isEmpty || m.paramSymss == List(Nil)
      def result(m: Symbol) = self.tpe.memberType(m) match { case MethodType(_, _, r) => r; case ByNameType(r) => r; case r => r }
      val declared = cls.body.collect { case d: DefDef => d.symbol; case v: ValDef => v.symbol }.filterNot(s => s == c.primaryConstructor || s.flags.is(Flags.Private) || s.flags.is(Flags.PrivateLocal))
      val parentClasses = c.typeRef.baseClasses.filterNot(b => b == c || b == anyRef || b == defn.AnyClass || b == product)
      if (c.typeRef <:< entity || declared.exists(_.name == "equals")) cls
      else {
        val inherited = parentClasses.flatMap(b => b.declaredMethods ++ b.declaredFields)
          .filterNot(m => m.flags.is(Flags.Private) || m.flags.is(Flags.Protected) || m.isClassConstructor || (m :: m.allOverriddenSymbols.toList).exists(o => o.owner == anyRef || o.owner == product || o.owner == defn.AnyClass))
        val props = (inherited ++ declared).filter(m => nullary(m) && !m.name.contains("$") && !(result(m) =:= TypeRepr.of[Unit])).distinctBy(_.name).map(_.name)
        def get(t: Term, n: String): Expr[Any] = {
          val s = declared.find(_.name == n).getOrElse(inherited.find(_.name == n).get)
          val sel = t.select(s); (if (s.paramSymss == List(Nil)) sel.appliedToNone else sel).asExprOf[Any]
        }
        val hashSym = Symbol.newMethod(c, "hashCode", MethodType(Nil)(_ => Nil, _ => TypeRepr.of[Int]), Flags.Override, Symbol.noSymbol)
        val eqSym = Symbol.newMethod(c, "equals", MethodType(List("other"))(_ => List(TypeRepr.of[Any]), _ => TypeRepr.of[Boolean]), Flags.Override, Symbol.noSymbol)
        // The quotes API can only declare members of classes that the macro itself makes, and this class is the user's.
        locally {
          import dotty.tools.dotc.core.Symbols
          given dotty.tools.dotc.core.Contexts.Context = quotes.asInstanceOf[scala.quoted.runtime.impl.QuotesImpl].ctx
          List(hashSym, eqSym).foreach(m => m.asInstanceOf[Symbols.Symbol].entered)
        }
        val hash = DefDef(hashSym, _ => Some(props.foldLeft('{ 37 })((acc, n) => '{ $acc * 17 + ${ get(self, n) }.## }).asTerm.changeOwner(hashSym)))
        val eq = DefDef(eqSym, { case List(List(other: Term)) =>
          val o = other.asExprOf[Any]; val me = self.asExprOf[AnyRef]
          c.typeRef.asType match { case '[c0] =>
            val same = props.foldLeft('{ true })((acc, n) => '{ $acc && ${ get(self, n) } == ${ get('{ $o.asInstanceOf[c0] }.asTerm, n) } })
            Some('{ $o match { case r: AnyRef => (r eq $me) || (r.getClass == $me.getClass && $same); case _ => false } }.asTerm.changeOwner(eqSym)) }
        })
        ClassDef.copy(cls)(cls.name, cls.constructor, cls.parents, cls.self, cls.body ++ List(hash, eq))
      }
    }
    new TreeMap {
      override def transformStatement(t: Statement)(o: Symbol) = super.transformStatement(t)(o) match {
        case c: ClassDef if c.name.startsWith("$anon") => rewrite(c)
        case s => s
      }
    }.transformTerm(f.asTerm)(Symbol.spliceOwner).asExprOf[F]
  }
}
