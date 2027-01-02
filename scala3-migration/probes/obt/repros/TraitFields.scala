import java.{util => ju}

trait T {
  private val hidden: ju.List[String] = new ju.ArrayList[String]()
  protected val shared: ju.List[String] = new ju.ArrayList[String]()
  def all = hidden.size + shared.size
}
class C extends T
