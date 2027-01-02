package stubs
import optimus.core._
import optimus.graph.diagnostics.Debugger
import optimus.platform._
import optimus.platform.dal.NoReadEmptyChecks._
import optimus.platform.util.ScenarioMap
import optimus.ui.HandlerResult
import optimus.platform.annotations.handle

/** Calls the methods that only work when the plugin replaces the call, so that StubCheck can tell whether it did. nodifyProperty is left out, as
 *  the 2.13 plugin does not replace this use of it either. */
@stored @entity class Item(val name: String)
@stored @entity class Box(val one: Item, val maybe: Option[Item], val many: Set[Item], val nested: Seq[Seq[Item]], val maybeMany: Option[Set[Item]]) {
  @node(tweak = true) def size: Int = 1
  @node def half(n: Int): Int = n / 2
  @node def batches(l: Seq[Int]): Seq[Int] = Lazy.take(l)
  val map: ScenarioMap[Int, String] = ScenarioMap()
  val tag: LocationTag = LocationTag.getTag()
  @node def derived: LocationTag = tag.withDerivedTag()
}
object Lazy extends IsolatedLazySeq { @node def f(i: Int): Int = i; @node def take(l: Seq[Int]): Seq[Int] = l.laze(2, 2)(_.map(i => f(i))).toList }
object Stubs {
  @entersGraph def run(b: Box): List[Any] = List(
    nodeOf(b.size), queuedNodeOf(b.size), nodeFutureOf(b.half(4)), nodeKeyOf(b.size), freshNodeOf(b.size), Debugger.showNode(b.size),
    DAL.referenceHolderOf(b.one), DAL.referenceHoldersOf(b.many),
    isOptionEmpty(b.maybe), isIterEmpty(b.many), isIterIterEmpty(b.nested), isOptionIterEmpty(b.maybeMany), isIterIterEmptyFlattened(b.nested), isOptionIterEmptyFlattened(b.maybeMany),
    Tweaks.byValue(b.size := 2), Tweaks.byName(b.size := b.half(4)), SimpleValueTweak(b.size)(3), TweakableNodeFunction(b.size),
    b.map.mapValues(s => Lazy.f(s.length)), b.map.filterKeys(k => Lazy.f(k) > 1), b.map.groupBy(k => Lazy.f(k)))
  @handle def later(b: Box): HandlerResult = HandlerResult.empty.withTweaksToRootScenario(() => Seq(SimpleValueTweak(b.size)(b.half(8))))
}
