package ide
import opt._
import opt.Api._
@entityA class Doc(val title: String) { @nodeA def words(sep: String) = title.split(sep).toList }
object Client {
  val d = Doc("a b")
  val p = Doc.words
  val e: Entity = d
  val n = asNode(d.words(" "))
}
