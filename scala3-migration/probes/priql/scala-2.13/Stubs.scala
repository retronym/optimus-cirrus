package optimus.platform.annotations.internal { class _reified extends scala.annotation.StaticAnnotation }
package optimus.scalacompat { package object collection {
  import scala.{collection => sc}
  type IterableLike[+A, +Repr] = sc.IterableOps[A, Any, Repr]
  type IterableOnceOps[+A, +CC[_], +C] = sc.IterableOnceOps[A, CC, C]
  type Iterable2[A, B] = sc.Iterable[(A, B)]
  type MapLike[K, +V, +Repr] = sc.MapOps[K, V, Iterable2, Repr]
  type SetLike[A, +Repr <: sc.SetOps[A, Any, Repr]] = sc.SetOps[A, Any, Repr]
  type TraversableLike[+A, +Repr] = IterableLike[A, Repr]
} }
package optimus.tools.scalacplugins.entity.reporter { object RelationalAlarms { val CANNOT_REIFY_ERROR = "Cannot reify the target code with error: "; val QUERY_NOT_REIFIED = "Optimus: (101002) Query providers such as the DAL cannot translate this lambda, so it will run on the client. Cannot reify '%s': %s" } }
package optimus.platform.internal {
  trait MacroBase { val c: scala.reflect.macros.blackbox.Context; def abort(b: String, a: Any): Nothing = c.abort(c.enclosingPosition, b + a)
    def alarm(b: String, pos: c.universe.Position, x: Any, y: Any): Unit = if (sys.props.contains("priql.warn")) c.info(pos, b.format(x, y), true) }
}
