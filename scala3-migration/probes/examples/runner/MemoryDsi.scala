package optimus.examplesrun

import java.time.Instant
import optimus.dsi.partitioning.PartitionMap
import optimus.dsi.session.EstablishSession
import optimus.platform._
import optimus.platform.dal.config._
import optimus.platform.dsi._
import optimus.platform.dsi.bitemporal.{Query => DsiQuery, _}
import optimus.platform.dsi.bitemporal.proto.FeatureInfo
import optimus.platform.pickling.PickledProperties
import optimus.platform.storable._
import scala.collection.mutable

/** A DAL that keeps every version of an entity in memory. Each version covers a range of valid time and a range of transaction time, and a write
 *  follows the rules that DALExample describes. */
class MemoryDsi extends DSI {
  private val versions = mutable.ListBuffer[PersistentEntity]()
  private val events = mutable.ListBuffer[SerializedBusinessEvent]()
  /** The versions that each event wrote. */
  private val writtenBy = mutable.Map[BusinessEventReference, Seq[VersionedReference]]()
  private def eventOf(e: PersistentEntity) = events.find(b => writtenBy(b.id).contains(e.versionedRef)).map(SerializedBusinessEventWithTTTo(_, TimeInterval.Infinity))
  /** Moves only when asked for the time, so that every run gives the same output. */
  private var clock = Instant.parse("2026-01-01T00:00:00Z")
  private def tick() = { clock = clock.plusSeconds(1); clock }

  def baseContext: Context = NamedContext("examples")
  def partitionMap: PartitionMap = PartitionMap.empty
  protected[optimus] def close(shutdown: Boolean): Unit = ()
  private[optimus] def setEstablishSession(e: => EstablishSession): Unit = ()
  protected[optimus] def serverFeatures(): SupportedFeatures = SupportedFeatures.None
  def supportsImpersonation: Boolean = false
  def executeMessagesCommands(cmds: Seq[MessagesCommand]): Seq[MessagesResult] = throw new UnsupportedOperationException

  private def matches(q: DsiQuery)(e: PersistentEntity): Boolean = q match {
    case ReferenceQuery(ref, _, _)     => e.entityRef == ref
    case SerializedKeyQuery(k, _, _)   => e.keys.contains(k)
    case EntityClassQuery(c, _)        => e.className == c || e.types.contains(c)
    case other                         => throw new UnsupportedOperationException(s"query $other")
  }
  private def at(t: DSIQueryTemporality)(e: PersistentEntity): Boolean = {
    import DSIQueryTemporality._
    t match {
      case At(vt, tt)              => e.vtInterval.contains(vt) && e.txInterval.contains(tt)
      case ValidTime(vt, read)     => e.vtInterval.contains(vt) && !e.txInterval.from.isAfter(read)
      case TxTime(tt)              => e.txInterval.contains(tt)
      case All(read)               => !e.txInterval.from.isAfter(read)
      case BitempRange(vs, ts, _)  => e.vtInterval.from.isBefore(vs.to) && vs.from.isBefore(e.vtInterval.to) && e.txInterval.from.isBefore(ts.to) && ts.from.isBefore(e.txInterval.to)
      case other                   => throw new UnsupportedOperationException(s"temporality $other")
    }
  }

  def executeReadOnlyCommands(reads: Seq[ReadOnlyCommand]): Seq[Result] = synchronized {
    reads.map {
      case GetInfo() => GetInfoResult(tick(), FeatureInfo(-1, "memory"))
      case Select(EventSerializedKeyQuery(k, _), _) => GetBusinessEventResult(events.filter(_.keys.contains(k)).toList)
      case Select(EventClassQuery(c, _), _)         => GetBusinessEventResult(events.filter(_.className == c).toList)
      case Select(EventReferenceQuery(r), _)        => GetBusinessEventResult(events.filter(_.id == r).toList)
      case Select(q, t)                             => SelectResult(versions.filter(e => matches(q)(e) && at(t)(e)).toList)
      case SelectSpace(q, t)                        => SelectSpaceResult(versions.filter(e => matches(q)(e) && at(t)(e)).map(e => SelectSpaceResult.Rectangle(e.txInterval, e.vtInterval, e.versionedRef, e.entityRef, None)).toList)
      case Count(q, t)                              => CountResult(versions.count(e => matches(q)(e) && at(t)(e)))
      case GetBusinessEventByKey(k, _)              => GetBusinessEventResult(events.filter(_.keys.contains(k)).toList)
      case GetAssociatedEntities(ref, vt, tt, _)     => SelectResult(versions.filter(e => writtenBy.getOrElse(ref, Nil).contains(e.versionedRef) && e.vtInterval.contains(vt) && e.txInterval.contains(tt)).toList)
      case GetEntityEventValidTimeline(ref, tt, vts) =>
        val seen = versions.filter(e => e.entityRef == ref && e.txInterval.contains(tt) && vts.forall(v => e.vtInterval.from.isBefore(v.to) && v.from.isBefore(e.vtInterval.to)))
        GetEntityEventValidTimelineLazyLoadResult(seen.sortBy(_.vtInterval.from).map(e => eventOf(e) -> e.vtInterval.from).toList)
      case GetEventTimeline(ref, _)                 => GetBusinessEventWithTTToResult(events.filter(_.id == ref).map(SerializedBusinessEventWithTTTo(_, TimeInterval.Infinity)).toList)
      case other                                    => throw new UnsupportedOperationException(s"read $other")
    }
  }

  private def isCurrent(e: PersistentEntity) = e.txInterval.to == TimeInterval.Infinity
  /** Ends the version that covers this valid time, and keeps the part of it that comes before. */
  private def cut(ref: EntityReference, vt: Instant, now: Instant): Option[PersistentEntity] = {
    val covering = versions.indexWhere(e => e.entityRef == ref && isCurrent(e) && e.vtInterval.contains(vt))
    if (covering < 0) None
    else {
      val e = versions(covering)
      versions(covering) = e.copy(txInterval = TimeInterval(e.txInterval.from, now))
      if (e.vtInterval.from.isBefore(vt)) versions += e.copy(vtInterval = ValidTimeInterval(e.vtInterval.from, vt), txInterval = TimeInterval(now))
      Some(e)
    }
  }

  private def write(be: WriteBusinessEvent, now: Instant): WriteBusinessEventResult = {
    val finals = mutable.Map[EntityReference, EntityReference]()
    val puts = be.puts.map(_.ent) ++ be.putSlots.map(_.ents.someSlot)
    def stored(e: SerializedEntity) = versions.find(v => v.className == e.className && v.keys.exists(k => k.unique && e.keys.contains(k))).map(_.entityRef)
    puts.foreach(e => finals(e.entityRef) = if (e.entityRef.isTemporary) stored(e).getOrElse(UUIDReferenceGenerator.generateEntityReference()) else e.entityRef)
    def fix(a: Any): Any = a match {
      case r: EntityReference => finals.getOrElse(r, r)
      case m: Map[_, _]       => m.map { case (k, v) => fix(k) -> fix(v) }
      case s: Set[_]          => s.map(fix)
      case s: Seq[_]          => s.map(fix)
      case o                  => o
    }
    def fixAll(p: PickledProperties) = PickledProperties(p.asMap.map { case (k, v) => k -> fix(v) })
    def fixKey(k: SerializedKey) = SerializedKey(k.typeName, k.properties.toMap.toSeq.map { case (n, v) => n -> fix(v) }, k.unique, k.indexed, k.refFilter)
    val vt = be.evt.validTime
    val invalidated = be.invalidates.flatMap(i => cut(i.er, vt, now).map(e => InvalidateAfterResult(i.er, e.types, e.keys, now)))
    val written = puts.map { e =>
      val ref = finals(e.entityRef)
      val lock = 1L + versions.count(_.entityRef == ref)
      val before = cut(ref, vt, now)
      val next = versions.filter(v => v.entityRef == ref && isCurrent(v) && v.vtInterval.from.isAfter(vt)).map(_.vtInterval.from).sorted.headOption
      val range = ValidTimeInterval(vt, before.map(_.vtInterval.to).orElse(next).getOrElse(TimeInterval.Infinity))
      val version = UUIDReferenceGenerator.generateVersionedReference
      versions += PersistentEntity(e.copy(entityRef = ref, properties = fixAll(e.properties), keys = e.keys.map(fixKey)), version, lock, range, TimeInterval(now))
      PutResult(ref, version, lock, range, None, now)
    }
    writtenBy(be.evt.id) = written.map(_.versionedRef)
    events += be.evt.copy(properties = fixAll(be.evt.properties), tt = now)
    WriteBusinessEventResult(written, invalidated, Nil, Nil, now)
  }

  def executeLeadWriterCommands(cmds: Seq[LeadWriterCommand]): Seq[Result] = synchronized {
    cmds.map {
      case p: PutApplicationEvent =>
        val now = tick()
        val written = p.bes.map(write(_, now))
        PutApplicationEventResult(SerializedAppEvent.empty(now, "", None, 0, 0, "", HostPort.NoHostPort, DalAppId.unknown, DalZoneId.unknown, None, Set.empty), written)
      case SystemCommand("delete_all") => versions.clear(); events.clear(); writtenBy.clear(); SystemCommandResult("OK")
      case other                       => throw new UnsupportedOperationException(s"write $other")
    }
  }
}
