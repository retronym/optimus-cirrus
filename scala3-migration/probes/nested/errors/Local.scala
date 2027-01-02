package eerr
import optimus.platform._
class Local { def f = { @entity class L; 1 } }
@entity class Val { @node(tweak = true) val v: Int = 1; def v_:=(i: Int): Seq[Tweak] = Nil }
