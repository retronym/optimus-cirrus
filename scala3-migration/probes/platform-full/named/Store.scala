package optimus.named
import optimus.dalroundtrip._
import optimus.platform._
import optimus.platform.dal._
import optimus.platform.storable._
import java.time.Instant
/** Entities and events, stored and read without starting reflection. */
object Store {
  @entersGraph def read(): Unit = `given`(validTime := Instant.parse("2026-06-01T00:00:00Z"), transactionTime := Instant.parse("2026-06-01T00:00:00Z")) {
    val d = Deal.get(7); println("### " + (d.name, d.desk.name, d.status, d.quote.on.name, d.money, d.tags.toList.sorted, d.pair._1.name, Booked.get("t1").by.name))
    val o = Owner.get("ann"); println("### " + (o.pets.map(_.name).toList.sorted, Deal.tags.find("y").map(_.id).toList.sorted))
  }
  def main(args: Array[String]): Unit = {
    val dsi = new MemoryDsi
    EvaluationContext.initialize(UntweakedScenarioState(new RuntimeEnvironment(null, DALEntityResolver.uniqueInstance(dsi))))
    optimus.dalroundtrip.Main.write(); optimus.dalroundtrip.Main.writeMore(); read()
    // Those of inherited and @backed properties too
    val stored = List(Desk.info, Deal.info, Bond.info, Bill.info, Pet.info, Owner.info, Booked.info).flatMap(_.properties).filter(_.isStored)
    println("### picklers = " + stored.count(p => (p.pickler ne null) && (p.unpickler ne null)) + " of " + stored.size)
    System.exit(0)
  }
}
