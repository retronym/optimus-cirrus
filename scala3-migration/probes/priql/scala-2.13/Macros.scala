package optimus.platform.relational.tree {
  import scala.reflect.macros.whitebox.Context
  trait TypeInfoImplicits { implicit def summon[T]: TypeInfo[T] = macro TypeInfoMacro.impl[T] }
  trait MethodPositionImplicits { implicit def position: MethodPosition = macro TypeInfoMacro.pos }
  object TypeInfoMacro {
    def pos(c: Context): c.Tree = { import c.universe._; val p = c.macroApplication.pos; q"new _root_.optimus.platform.relational.tree.MethodPosition(${p.line + ":" + p.column})" }
    def impl[T: c.WeakTypeTag](c: Context): c.Tree = {
      import c.universe._
      val TI = q"_root_.optimus.platform.relational.tree.TypeInfo"
      def cls(t: Type) = Literal(Constant(t)) // as reifyRuntimeClass does in the real TypeInfo macro
      def go(t0: Type): Tree = t0.dealias match {
        case RefinedType(ps, decls) =>
          val ps1 = ps.filterNot(_ =:= typeOf[AnyRef])
          q"$TI.make(_root_.scala.List(..${ps1.map(cls)}), _root_.scala.List(..${decls.toList.filter(_.isMethod).map(_.name.decodedName.toString)}), _root_.scala.List(..${ps1.flatMap(_.typeArgs).map(go)}))"
        case t if t =:= typeOf[Any] || t =:= typeOf[Nothing] => q"$TI.ANY"
        case t if t =:= typeOf[Unit] => q"$TI.UNIT"
        case t => q"$TI.make(_root_.scala.List(${cls(t)}), _root_.scala.Nil, _root_.scala.List(..${t.widen.typeArgs.map(go)}))"
      }
      q"${go(weakTypeOf[T])}.asInstanceOf[_root_.optimus.platform.relational.tree.TypeInfo[${weakTypeOf[T]}]]"
    }
  }
}
package optimus.platform.relational { package object tree { def typeInfo[T]: optimus.platform.relational.tree.TypeInfo[T] = macro optimus.platform.relational.tree.TypeInfoMacro.impl[T] } }
package optimus.platform {
  import optimus.platform.relational._
  import optimus.platform.relational.tree._
  import scala.reflect.macros.blackbox.Context
  import scala.util.Try
  trait Query[+T] extends QueryBase[T] {
    final def map[U](f: T => U)(implicit t: TypeInfo[U], pos: MethodPosition): Query[U] = macro QM.map[T, U]
    final def flatMap[U](f: T => Query[U])(implicit t: TypeInfo[U], pos: MethodPosition): Query[U] = macro QM.flatMap[T, U]
    final def filter(p: T => Boolean)(implicit pos: MethodPosition): Query[T] = macro QM.filter[T]
    final def withFilter(p: T => Boolean)(implicit pos: MethodPosition): Query[T] = macro QM.filter[T]
    final def groupBy[U](f: T => U)(implicit t: TypeInfo[U], pos: MethodPosition): Query[(U, Query[T])] = macro QM.groupBy[T, U]
    final def average[U >: T](implicit avg: Avg[U]): avg.Result = macro QM.average0[T, U]
    final def average[U](f: T => U)(implicit avg: Avg[U]): avg.Result = macro QM.average[T, U]
    // an ordinary overload of the macro method groupBy
    final def groupBy[K >: T](implicit k: TypeInfo[K]): Query[K] = this
  }
  class JoinQuery[+L, +R](val data: Seq[(L, R)], val src: Query[_], val op: String, val lam: Option[() => Try[LambdaElement]]) extends Query[(L, R)] {
    final def on(f: (L, R) => Boolean): JoinQuery[L, R] = macro QM.on[L, R]
    def on(fields: Seq[String]): JoinQuery[L, R] = new JoinQuery(data, this, "ON_FIELDS" + fields, None)
  }
  object QM {
    private def lam(c: Context)(f: c.Tree): c.Tree = { import c.universe._
      new LambdaReifier[c.type](c).reifyOption(f).map(t => q"_root_.scala.Some(() => _root_.scala.util.Try(_root_.optimus.platform.relational.PostMacroRewriter.rewrite(${t.tree})))").getOrElse(q"_root_.scala.None") }
    private def go(c: Context)(m: String, f: c.Tree)(is: c.Tree*): c.Tree = { import c.universe._
      q"_root_.optimus.platform.QueryOps(${c.prefix.tree}).${TermName(m)}(_root_.optimus.platform.Lambda1.create($f, ${lam(c)(f)}))(..$is)" }
    def map[T, U](c: Context)(f: c.Tree)(t: c.Tree, pos: c.Tree): c.Tree = go(c)("map", f)(t, pos)
    def flatMap[T, U](c: Context)(f: c.Tree)(t: c.Tree, pos: c.Tree): c.Tree = go(c)("flatMap", f)(t, pos)
    def filter[T](c: Context)(p: c.Tree)(pos: c.Tree): c.Tree = go(c)("filter", p)(pos)
    def groupBy[T, U](c: Context)(f: c.Tree)(t: c.Tree, pos: c.Tree): c.Tree = go(c)("groupBy", f)(t, pos)
    def average[T, U](c: Context)(f: c.Tree)(avg: c.Tree): c.Tree = go(c)("average", f)(avg)
    def average0[T, U](c: Context)(avg: c.Tree): c.Tree = { import c.universe._; q"_root_.optimus.platform.QueryOps(${c.prefix.tree}).average0($avg)" }
    def on[L, R](c: Context)(f: c.Tree): c.Tree = { import c.universe._; q"_root_.optimus.platform.JoinQueryOps(${c.prefix.tree}).on(_root_.optimus.platform.Lambda2.create($f, ${lam(c)(f)}))" }
  }
}
