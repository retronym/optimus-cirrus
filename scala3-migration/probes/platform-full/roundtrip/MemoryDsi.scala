package optimus.dalroundtrip
import java.time.Instant
import optimus.dsi.session.EstablishSession
import optimus.dsi.partitioning.PartitionMap
import optimus.platform._
import optimus.platform.dsi._
import optimus.platform.dsi.bitemporal._
import optimus.platform.dsi.bitemporal.proto.FeatureInfo
import optimus.platform.dal.config._
import optimus.platform.pickling.PickledProperties
import optimus.platform.storable._
import scala.collection.mutable

/** A DAL that keeps what is written in memory, as it arrives. Reads answer the queries of the test with the latest version. */
class MemoryDsi extends DSI {
  val entities = mutable.LinkedHashMap[EntityReference, PersistentEntity]()
  val events = mutable.LinkedHashMap[BusinessEventReference, SerializedBusinessEvent]()
  val log = mutable.ListBuffer[String]()
  private var tt = Instant.parse("2026-01-01T00:00:00Z")
  private def tick() = { tt = tt.plusSeconds(1); tt }

  def baseContext: Context = DefaultContext
  def partitionMap: PartitionMap = PartitionMap.empty
  protected[optimus] def close(shutdown: Boolean): Unit = ()
  private[optimus] def setEstablishSession(e: => EstablishSession): Unit = ()
  protected[optimus] def serverFeatures(): SupportedFeatures = SupportedFeatures.None
  def supportsImpersonation: Boolean = false
  def executeMessagesCommands(cmds: Seq[MessagesCommand]): Seq[MessagesResult] = throw new UnsupportedOperationException

  def executeReadOnlyCommands(reads: Seq[ReadOnlyCommand]): Seq[Result] = reads.map {
    case GetInfo() => GetInfoResult(tt, FeatureInfo(-1, "memory"))
    case Select(q, _) =>
      def keyed(k: SerializedKey, keys: Seq[SerializedKey]) = keys.contains(k)
      q match {
        case ReferenceQuery(ref, _, _) => log += "by reference"; SelectResult(entities.get(ref).toList)
        case SerializedKeyQuery(k, _, _) => log += s"by key ${k.properties.toMap.toList.sortBy(_._1)}"; SelectResult(entities.values.filter(e => keyed(k, e.keys)).toList)
        case EntityClassQuery(c, _) => log += s"by class $c"; SelectResult(entities.values.filter(e => e.className == c || e.types.contains(c)).toList)
        case LinkageQuery(parent, name, child) =>
          log += s"by link $parent.$name"
          SelectResult(entities.values.filter(_.linkages.exists(_.exists { case (p, links) => p.propertyName == name && p.typeName == parent && links.exists(_.permRef == child) })).toList)
        case EventSerializedKeyQuery(k, _) => log += "event by key"; GetBusinessEventResult(events.values.filter(e => keyed(k, e.keys)).toList)
        case EventClassQuery(c, _) => log += "event by class"; GetBusinessEventResult(events.values.filter(_.className == c).toList)
        case EventReferenceQuery(r) => log += "event by reference"; GetBusinessEventResult(events.get(r).toList)
        case other => throw new UnsupportedOperationException(s"query $other")
      }
    case GetBusinessEventByKey(k, _) => log += "event by key"; GetBusinessEventResult(events.values.filter(_.keys.contains(k)).toList)
    case other => throw new UnsupportedOperationException(s"read $other")
  }

  def executeLeadWriterCommands(cmds: Seq[LeadWriterCommand]): Seq[Result] = cmds.map {
    case p: PutApplicationEvent =>
      val now = tick()
      val written = p.bes.map { be =>
        val finals = mutable.Map[EntityReference, EntityReference]()
        val puts = be.puts.map(_.ent) ++ be.putSlots.map(_.ents.someSlot)
        puts.foreach(e => finals(e.entityRef) = if (e.entityRef.isTemporary) UUIDReferenceGenerator.generateEntityReference() else e.entityRef)
        def fix(a: Any): Any = a match {
          case r: EntityReference => finals.getOrElse(r, r)
          case m: Map[_, _] => m.map { case (k, v) => fix(k) -> fix(v) }
          case s: Set[_] => s.map(fix)
          case s: Seq[_] => s.map(fix)
          case o => o
        }
        def fixAll(p: PickledProperties) = PickledProperties(p.asMap.map { case (k, v) => k -> fix(v) })
        def fixKey(k: SerializedKey) = SerializedKey(k.typeName, k.properties.toMap.toSeq.map { case (n, v) => n -> fix(v) }, k.unique, k.indexed, k.refFilter)
        val results = puts.map { e =>
          val ref = finals(e.entityRef)
          val vref = UUIDReferenceGenerator.generateVersionedReference
          val vt = ValidTimeInterval.from(be.evt.validTime)
          entities(ref) = PersistentEntity(e.copy(entityRef = ref, properties = fixAll(e.properties), keys = e.keys.map(fixKey),
            linkages = e.linkages.map(_.map { case (k, links) => k -> links.map(l => SerializedEntity.EntityLinkage(finals.getOrElse(l.permRef, l.permRef))) })), vref, 1L, vt, TimeInterval(now))
          PutResult(ref, vref, 1L, vt, None, now)
        }
        events(be.evt.id) = be.evt.copy(properties = fixAll(be.evt.properties), tt = now)
        WriteBusinessEventResult(results, Nil, Nil, Nil, now)
      }
      PutApplicationEventResult(SerializedAppEvent.empty(now, "", None, 0, 0, "", HostPort.NoHostPort, DalAppId.unknown, DalZoneId.unknown, None, Set.empty), written)
    case other => throw new UnsupportedOperationException(s"write $other")
  }
}
