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
package optimus.utils

import scala.language.experimental.macros

private[utils] trait OptishMacros extends Any {
  def b: Boolean

  /**
   * boolExpr -?> something = if(boolExpr) Some(something) else None
   */
  def so[T](t: T): Option[T] = macro EndoishMacros.condOption[T]
}

private[utils] trait EndoishMacros[T] extends Any {
  def t: T

  /**
   * A.k.a. pipe forward in F#. x |> f |> g |> h == h(g(f(x))
   */
  def |>[U](f: T => U): U = macro EndoishMacros.pipeImpl[T, U]
  def pipe[U](f: T => U): U = macro EndoishMacros.pipeImpl[T, U]

  // Transform if a condition is met:
  //   myList.applyIf(doScaleUp)(_.map(x => 100*x))
  def applyIf[U >: T](cond: Boolean)(f: T => U): U = macro EndoishMacros.applyIfCondImpl[T, U]

  // Transform in one of two ways, based on condition:
  //   myList.applyOr(scaleUpOrDrop)(_.map(x => 100*x))(_.filter(myPred))
  def applyOr[U >: T](cond: Boolean)(f: T => U)(g: T => U): U = macro EndoishMacros.applyOrCondImpl[T, U]

  // Transform if a predicate is met:
  //   myList.applyIf(pred(_))(_.map(x => 100*x))
  def applyIf[U >: T](cond: T => Boolean)(f: T => U): U = macro EndoishMacros.applyIfFuncImpl[T, U]
}

private[utils] trait EndoListMacros[A] extends Any {
  def l: List[A]

  // note: operators must begin and end with : to have both the right associativity and precedence

  // TODO (https://issues.scala-lang.org/browse/SI-1980): Enable after laziness properly implemented for
  // right-associative operators.  Expected fix in 2.13: https://github.com/scala/scala/pull/5969
  // def :?:[B >: A](tup: (Boolean, B)): List[B] = macro EndoishMacros.prependIf[B]

  /**
   * The candidatePrependeeExpr will be evaluated and prepended only if booleanExpr is true. otherPrependee ::
   * booleanExpression.so(candidatePrependeeExpr) :?: someList
   */
  def :?:[B >: A](b: Option[B]): List[B] = macro EndoishMacros.prependIfNotNone[B]

  /**
   * The candidatePrependeeExpr will be evaluated, and prepended if it is not null. otherPrependee ::
   * possiblyNullPrependee :?: someListbbb
   */
  def :?:[B >: A](b: B): List[B] = macro EndoishMacros.prependIfNotNull[B]
}

object EndoishMacros {
  import scala.reflect.macros.blackbox.Context

  def condOption[T: c.WeakTypeTag](c: Context)(t: c.Expr[T]): c.Expr[Option[T]] = {
    import c.universe._
    val thiz = q"${c.prefix}.b"
    val thisTmp = internal.reificationSupport.freshTermName("thiz")
    val ret = q"{val $thisTmp = $thiz; if ($thisTmp.b) Some($t) else None}"
    c.Expr[Option[T]](MacroUtils.typecheckAndValidate(c)(ret))
  }

  def prependIfNotNull[B: c.WeakTypeTag](c: Context)(b: c.Expr[B]): c.Expr[List[B]] = {
    import c.universe._
    val thiz = q"${c.prefix}.l"
    val thisTmp = internal.reificationSupport.freshTermName("thiz")
    val candidateTmp = internal.reificationSupport.freshTermName("cand")
    val ret =
      q"{val $thisTmp = $thiz; val $candidateTmp = $b; if (($candidateTmp) ne null) { $candidateTmp :: $thisTmp } else { $thisTmp }}"
    c.Expr[List[B]](MacroUtils.typecheckAndValidate(c)(ret))
  }

  def prependIfNotNone[B: c.WeakTypeTag](c: Context)(b: c.Expr[Option[B]]): c.Expr[List[B]] = {
    import c.universe._
    val thiz = q"${c.prefix}.l"
    val thisTmp = internal.reificationSupport.freshTermName("thiz")
    val candidateTmp = internal.reificationSupport.freshTermName("cand")
    val ret =
      q"{val $thisTmp = $thiz; val $candidateTmp = $b; if ($candidateTmp.isDefined) { $candidateTmp.get :: $thisTmp } else { $thisTmp }}"
    c.Expr[List[B]](MacroUtils.typecheckAndValidate(c)(ret))
  }

  /*
TODO (https://issues.scala-lang.org/browse/SI-1980): Enable after laziness properly implemented for
right-associative operators.  Expected fix in 2.13: https://github.com/scala/scala/pull/5969

def prependIf[B: c.WeakTypeTag](c: Context)(tup: c.Expr[(Boolean, B)]): c.Expr[List[B]] = {
  import c.universe._
  val thiz = q"${c.prefix}.l"
  val thisTmp = internal.reificationSupport.freshTermName("thiz")
  val ret = try {
    // Try to extract (cond, candidate) directly from the tuple.  This won't work if the user (or the compiler) has
    // stuck the tuple into a temporary variable.
    val q"(..$exprs)" = tup
    val Seq(cond, x) = exprs
    q"""{ val $thisTmp = $thiz;
          if ($cond) {
            $x :: $thisTmp
           } else { $thisTmp }}"""
  } catch {
    case e: MatchError =>
      val tupTmp = internal.reificationSupport.freshTermName("tup")
      q"""{ val $thisTmp = $thiz;
            val $tupTmp = $tup;
            if (($tupTmp)._1) {
               ($tupTmp)._2 :: $thisTmp
            } else { $thisTmp }}"""
  }
  c.info(c.enclosingPosition, ret.toString, true)
  c.Expr[List[B]](ret)
}
   */

  def applyIfCondImpl[T: c.WeakTypeTag, U: c.WeakTypeTag](c: Context)(cond: c.Expr[Boolean])(f: c.Expr[T => U]) = {
    import c.universe._
    val eo = f.tree.symbol.owner
    val (tmpVd, tmpSymbol) = MacroUtils.temporaryValDef(c)("thiz", eo, q"${c.prefix}.t")
    val inlinedApply = MacroUtils.applyFunctionToSym(c)(f.tree, tmpSymbol)
    val ret = q"{$tmpVd; if ($cond) { $inlinedApply } else { $tmpSymbol}}"
    MacroUtils.typecheckAndValidate(c)(ret)
  }

  def applyOrCondImpl[T: c.WeakTypeTag, U: c.WeakTypeTag](c: Context)(cond: c.Expr[Boolean])(f: c.Expr[T => T])(
      g: c.Expr[T => U]) = {
    import c.universe._
    val (tmpVd, tmpSymbol) = MacroUtils.temporaryValDef(c)("thiz", f.tree.symbol.owner, q"${c.prefix}.t")
    val inlinedApply1 = MacroUtils.applyFunctionToSym(c)(f.tree, tmpSymbol)
    val inlinedApply2 = MacroUtils.applyFunctionToSym(c)(g.tree, tmpSymbol)
    val ret = q"{$tmpVd; if ($cond) { $inlinedApply1 } else { $inlinedApply2 }}"
    MacroUtils.typecheckAndValidate(c)(ret)
  }
  def applyIfFuncImpl[T: c.WeakTypeTag, U: c.WeakTypeTag](c: Context)(cond: c.Expr[T => Boolean])(
      f: c.Expr[T => U]) = {
    import c.universe._
    val (tmpVd, tmpSymbol) = MacroUtils.temporaryValDef(c)("thiz", f.tree.symbol.owner, q"${c.prefix}.t")
    val inlinedApply1 = MacroUtils.applyFunctionToSym(c)(cond.tree, tmpSymbol)
    val inlinedApply2 = MacroUtils.applyFunctionToSym(c)(f.tree, tmpSymbol)
    val ret = q"{$tmpVd; if ($inlinedApply1) { $inlinedApply2 } else { $tmpSymbol }}"
    MacroUtils.typecheckAndValidate(c)(ret)
  }

  def pipeImpl[T: c.WeakTypeTag, U: c.WeakTypeTag](c: Context)(f: c.Expr[T => U]) = {
    import c.universe._
    val argVal = q"${c.prefix.tree}.t"
    val tree = MacroUtils.applyFunctionInline(c)(f.tree, argVal)
    c.Expr[U](tree) // Already validated
  }
}
