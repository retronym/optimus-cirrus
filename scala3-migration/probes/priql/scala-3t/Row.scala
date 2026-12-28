package optimus.platform { trait Row extends scala.reflect.Selectable }
package optimus { package object platform { implicit def rowSelectable(x: AnyRef): scala.reflect.Selectable = scala.reflect.Selectable.reflectiveSelectable(x) } }
