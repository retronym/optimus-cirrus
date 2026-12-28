package optimus.storedtest
import optimus.graph.ReallyNontweakablePropertyInfo
import optimus.platform._
import Api._
import optimus.platform.storable._

@embeddable final case class Money(amount: Int, currency: String)
@embeddable sealed trait Status
object Status { @embeddable case object Open extends Status; @embeddable final case class Closed(by: String) extends Status }
@stored @entity trait Named { val name: String }
@stored @entity class Account(val name: String, val balance: Money, val status: Status = Status.Open) extends Named {
  val label: String = name + "/" + balance.currency
  @node def doubled: Int = balance.amount * 2
  @node(tweak = true) def rate: Int = 3
  @node def scaled: Int = balance.amount * rate
}
@entity class Plain(val n: Int, hidden: Int) { val twice = n * 2; val kept = n + hidden; @node def total: Int = twice + hidden }

object Main {
  def show(n: String)(v: => Any): Unit = println(s"### $n = ${try v catch { case t: Throwable => "THROWS " + t }}")
  def properties(i: optimus.entity.ClassEntityInfo) = i.properties.map(p => (p.name, p.snapFlags, p.getClass.getSimpleName)).toList
  @entersGraph def run(): Unit = {
    val a = Account("x", Money(5, "AUD"))
    show("properties")(properties(Account.info))
    show("trait properties")(properties(Named.info))
    show("properties without @stored")(properties(Plain.info))
    show("is stored")((Account.info.isStorable, Named.info.isStorable, Plain.info.isStorable))
    show("values")(Account.info.properties.collect { case p: ReallyNontweakablePropertyInfo[_, _] => p.name -> p.asInstanceOf[ReallyNontweakablePropertyInfo[Account, Any]].getValue(a) }.toList)
    show("equal")((a == Account("x", Money(5, "AUD")), a == Account("x", Money(6, "AUD")), a.hashCode == Account("x", Money(5, "AUD")).hashCode))
    show("nodes")((a.doubled, a.scaled, `given`(Account.rate := 10) { a.scaled }))
    show("temporary")(a.dal$isTemporary)
    show("embeddable tags")(Status.asInstanceOf[EmbeddableTraitCompanionBase].subtypeSimpleNameToClass.toList.map { case (k, v) => k -> v.getName }.sorted)
    show("annotations")(List(classOf[Account], classOf[Named], classOf[Plain], classOf[Money], classOf[Status], Status.Open.getClass).map(c =>
      c.getAnnotations.map(_.toString).filter(_.contains("MetaData")).map(s => (s.takeWhile(_ != '(').split('.').last, "is\\w+=true".r.findAllIn(s).toList.sorted)).toList))
  }
  def main(a: Array[String]): Unit = { EvaluationContext.initializeWithoutRuntime(); run(); System.exit(0) }
}
