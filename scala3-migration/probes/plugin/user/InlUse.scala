package inluse
import inl._
object Use {
  def main(args: Array[String]): Unit = {
    val i = new I(1)
    println("inline public: " + i.viaPub(1) + " lifted: " + i.liftedPub(2))
    println("inline private: " + scala.util.Try(i.viaPrivate(2)))
  }
}
