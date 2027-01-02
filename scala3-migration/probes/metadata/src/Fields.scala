package md
import optimus.platform._
import mdlib._
import optimus.datatype._
import optimus.datatype.Classification._
import optimus.datatype.datacatalog._
@stored @entity(schemaVersion = 3) class V3(val a: Int)
@stored @entity(schemaVersion = 0) class V0(val a: Int)
@stored @entity trait VT { val a: Int }
class Boss extends Worker
@embeddable final case class Address(city: City[Client], zip: Option[ZipPostalCode[Worker]], n: Int)
@embeddable final case class Outer(address: Address, name: FullName[Boss])
@stored @entity class Person(val name: FullName[Client], val mail: Option[EmailAddress[Worker]], val home: Address, val o: Outer, val n: Int)
@stored @entity class Sub(name: FullName[Client], mail: Option[EmailAddress[Worker]], home: Address, o: Outer, n: Int, val extra: UserID[ThirdParty]) extends Person(name, mail, home, o, n)
@entity class Body(val k: Int) { val c: City[Boss] = City("x"); @node def d: City[Boss] = City("y"); def e: Country[Client] = Country("z") }
@meta(Own, Cat) @stored @entity class M1(val a: Int)
@meta(Cat) @stored @entity trait M2 { val a: Int }
@stored @entity class M3(val a: Int) extends M2
@meta(Own, Cat, "words", Ctl, Ups) @stored @entity class M4(val a: Int)
@meta(Skip) @entity object M5
@meta(Cat) @entity class M6(val a: Int)
@entity class FM(val a: Int) { @fieldMeta("d", List(new Phone[Client], new Phone[Worker])) @node def f: Int = 1 }
@entity class FM2(@fieldMeta("d", List(new Phone[Client], new Phone[Worker])) val a: Int)
@entity class One(val name: FullName[Client])
@entity class Two(nm: FullName[Client]) extends One(nm)
@entity class Three(nm: FullName[Client]) { @node def d: Int = nm.hashCode }
@entity class Four(val k: Int) { private[this] val s: City[Client] = City("x"); private val t: City[Client] = City("x"); @node def d: Int = s.hashCode + t.hashCode }
@entity class Five(val name: Option[PIIElement[Client]], val p: PIIElement[_ <: Worker])
