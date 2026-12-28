// Compile-only stand-ins for the parts of dal_client and versioning_runtime that need sources missing from the
// public export. None of them takes part in producing a name.
package optimus.platform {
  import optimus.platform.pickling._
  trait BusinessEvent extends storable.Storable
  object BusinessEvent {
    def eventpickler: Pickler[BusinessEvent] = ???
    def eventunpickler: Unpickler[BusinessEvent] = ???
  }
}
package optimus.platform.storable {
  trait EventCompanionBase[T <: optimus.platform.BusinessEvent]
  trait HolderStub[T <: Storable] extends ReferenceHolder[T] {
    def payload$queued: optimus.graph.NodeFuture[T] = ???
    def payloadType: Option[HolderType[_ <: T]] = None
  }
  final case class EntityReferenceHolder[T <: Entity](ref: EntityReference, tc: optimus.platform.TemporalContext) extends HolderStub[T] {
    def payload: T = ???
  }
  final case class InMemoryReferenceHolder[T <: Storable](payload: T) extends HolderStub[T]
}
package optimus.platform.internal {
  object TemporalSource { def loadContext: optimus.platform.TemporalContext = ??? }
}
package optimus.platform.versioning {
  import optimus.platform.TemporalContext
  import optimus.platform.pickling.PickledProperties
  object TransformerRegistry {
    def getWriteShapes(className: String): Map[Int, Shape] = Map.empty
    def versionToWrite(c: String, p: PickledProperties, slot: Int, t: TemporalContext): Option[Map[Int, PickledProperties]] = None
  }
}
package optimus.platform.dal {
  import optimus.platform._
  import optimus.platform.pickling._
  import optimus.platform.storable._
  trait StorableSerializer {
    @async final def version(
        className: String,
        properties: PickledProperties,
        context: TemporalContext,
        applyForceTransformation: Boolean = true): PickledProperties = properties
  }
  trait EntityResolverReadImpl extends EntityResolver {
    @node def findByReferenceWithType(
        ref: EntityReference,
        tc: TemporalContext,
        c: Class[_ <: Entity],
        clazzIsActualType: Boolean,
        reason: optimus.platform.temporalSurface.operations.EntityReferenceQueryReason): Entity = ???
  }
  trait EntitySerialization {
    abstract class InliningOutputStream(refs: scala.collection.mutable.Map[Entity, EntityReference])
        extends PropertyMapOutputStream(refs) { def newInstance: InliningOutputStream }
  }
}
