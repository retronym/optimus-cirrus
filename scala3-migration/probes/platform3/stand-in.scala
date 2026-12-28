package optimus
/** Stands in for the package object of the platform module, which can't be built from the public export. */
package object platform extends optimus.platform.AsyncImplicits with optimus.core.CoreAPI with optimus.core.SourceAPI with optimus.utils.datetime.OrderingImplicits with optimus.utils.CollectionUtils with optimus.utils.OptimusStringUtils {
  type NodeFunction[-T, +R] = optimus.platform.NodeFunction1[T, R]
}
