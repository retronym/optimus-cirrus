package optimus.platform.datatest
import java.time.Instant
import optimus.platform._
import optimus.platform.dal._
import optimus.platform.relational._
import optimus.platform.relational.tree.{FieldDescriptor, MemberDescriptor}
import optimus.platform.storable._

@embeddable(projected = true) final case class City(@projected(indexed = true) name: String, zip: Int) { @reified final def label: String = name }
@embeddable(projected = true) final case class Address(@projected city: City, @projected(queryable = false) street: Option[String])
object Address { val none = 1 }

@stored(monoTemporal = true) @entity class Mono(@key val n: Int)
@stored(fullTextSearch = true) @entity class Text(@fullTextSearch val words: String, val n: Int)
@stored @entity(schemaVersion = 3) class Versioned(val n: Int)
@stored @entity class Plain(val n: Int)
@entity object Single
@stored(projected = true) @entity class Person(@projected(indexed = true) val name: String, @projected val age: Int, @projected val home: Address, val note: String) {
  @projected(indexed = true) def cityName: String = home.city.name
  @projected def zip = home.city.zip
  @projected @key def id = (name, age)
  @projected @indexed def byAge: Int = age
  @reified final def isAdult: Boolean = age >= 18
  @reified final def olderThan(n: Int): Boolean = this.age > n
  @reified final def livesIn(city: String, age: Int): Boolean = home.city.name == city && this.age == age
}
object Person { val limit = 3 }
@event(projected = true) final class Moved(@projected val who: String, @projected val to: Address) { @projected def toCity: String = to.city.name }

object Projected {
  def show(n: String)(v: => Any): Unit = println(s"### $n = ${try v catch { case t: Throwable => "THROWS " + t }}")
  def text(m: MemberDescriptor): String = m match {
    case f: FieldDescriptor => (f.name, f.fieldType.name, f.metadata.toList.map { case (k, v) => k -> (v match { case Some(u) => u.getClass.getSimpleName.stripSuffix("$"); case o => if (k == "unpickler") o.getClass.getSimpleName.stripSuffix("$") else o }) }.sortBy(_._1)).toString
  }
  def plan(q: Query[_]): String = Query.printQueryExplain(q).split("\n").drop(3).map(_.split("\\|\\|").lift(3).fold("")(_.trim)).mkString(" ").trim
  def path(c: Class[_], m: String): Any = c.getMethod(m).getAnnotation(classOf[annotations.internal.AccelerateInfoAnnotation]) match { case null => null; case a => "<" + a.path + ">" }
  @entersGraph def run(): Unit = {
    show("described by the entity")(Person.info.extraProjectedMembers.map(text).sorted)
    show("described by an embeddable")((City.projectedMembers.map(text), Address.projectedMembers.map(text)))
    show("paths")(List("cityName", "zip", "id", "byAge", "isAdult").map(m => m -> path(classOf[Person], m)))
    show("metadata")(List(classOf[Person], classOf[City], classOf[Mono], classOf[Text], classOf[Versioned], classOf[Plain], Single.getClass).map(c => c.getSimpleName -> c.getAnnotations.toList.map(_.toString).filter(_.contains("MetaData")).map(_.replaceAll(".*[.]", "").replaceAll("MetaDataAnnotation", "").replaceAll("[^(,]*=false,? ?|slotNumber=0,? ?", ""))))
    show("mono-temporal")(List(Person.info, Mono.info, Plain.info).map(_.monoTemporal))
    show("path of an event")(path(classOf[Moved], "toCity"))
    show("projected vals")(plan(from(Person).filter(p => p.age > 3 && p.name == "x")))
    show("projected path")(plan(from(Person).filter(p => p.cityName == "x")))
    show("projected path of an inferred type")(plan(from(Person).filter(p => p.zip == 3).map(p => p.zip)))
    show("inside an embeddable")(plan(from(Person).filter(p => p.home.city.name == "x")))
    show("reified")(plan(from(Person).filter(p => p.isAdult)))
    show("reified with a parameter")(plan(from(Person).filter(p => p.olderThan(5))))
    show("reified with a parameter of the same name")(plan(from(Person).filter(p => p.livesIn("x", 7))))
    show("reified of an embeddable")(plan(from(Person).filter(p => p.home.city.label == "x")))
    show("columns")(plan(from(Person).map(p => (p.name, p.zip))))
    show("sorted")(plan(from(Person).sortBy(p => p.cityName)))
  }
  def main(a: Array[String]): Unit = {
    EvaluationContext.initialize(UntweakedScenarioState(new RuntimeEnvironment(null, null))); run(); System.exit(0) }
}
