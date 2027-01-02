package mdlib
import optimus.platform._
import optimus.datatype._
import optimus.datatype.Classification._
import optimus.datatype.datacatalog._
object Own extends OwnershipMetadata { def owner: MetadataOwner = MetadataOwner("a", "b") }
object Cat extends DalMetadata
object Skip extends OptOut
class Phone[T <: DataSubjectCategory] extends FieldPiiClassification[T]
object Ctl extends optimus.platform.catalog.Controls { def dqControls = Nil }
object Ups extends optimus.platform.catalog.UpstreamDatasets { def upstreamDatasets = Nil }
