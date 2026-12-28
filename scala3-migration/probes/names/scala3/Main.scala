package optimus.platform.names

object Main {
  def main(args: Array[String]): Unit = CorpusTypeInfos.all.foreach { case (label, info) => println(s"$label = ${info.name}") }
}
