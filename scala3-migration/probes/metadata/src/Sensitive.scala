package md.sensitive
import optimus.platform._
import optimus.datatype._
import optimus.datatype.Classification._
object Types { type ClientName = FullName[Client]; type MaybeCity = Option[City[Client]] }
import Types._
@embeddable final case class Home(city: City[Client])
@entity trait Named { val name: FullName[Client] }
@entity trait Preset { val name: FullName[Client] = FullName("x"); val home: Home = Home(City("y")); private val alias: ClientName = FullName("z"); @node def n: Int = alias.hashCode }
@entity trait Generic { val name: PIIElement[_ <: Worker] }
@stored @entity trait StoredNamed { val name: FullName[Client] }
@embeddable trait Contact { val name: FullName[Client] }
@embeddable final case class Friend(name: FullName[Client]) extends Contact
@entity class Named1(val name: FullName[Client]) extends Named
@entity abstract class Named2 extends Named
@entity class Preset1 extends Preset
@stored @entity class Aliased(val name: ClientName, val city: MaybeCity, val other: Option[ClientName], val home: Home)
@stored @entity class Aliased1(name: ClientName, city: MaybeCity, other: Option[ClientName], home: Home) extends Aliased(name, city, other, home)
@entity trait Second { val second: City[Client] = City("2"); val third: Int = 3; val fourth: Option[City[Worker]] = None }
@entity class Both(val own: FullName[Client], val own2: FullName[Client]) extends Preset with Second { val body: City[Client] = City("b") }
@entity class Both1 extends Preset1 with Second
@entity class Both2(override val name: FullName[Client]) extends Preset
@stored @entity trait StoredPreset { val name: FullName[Client] = FullName("x"); val n: Int }
@stored @entity class StoredPreset1(val n: Int) extends StoredPreset
@stored @entity trait StoredHome { val home: Home = Home(City("x")); val n: Int }
@stored @entity class StoredHome1(val n: Int) extends StoredHome
