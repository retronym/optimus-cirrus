//> using scala 2.13.18
//> using dep org.scalameta::scalameta:4.13.9
import scala.meta._
import java.nio.file._
/** Cut CUTS.tsv < "file<TAB>offset<TAB>message" lines: replaces the smallest member body around each offset with ???, or removes the import or member if the offset is in its
 *  signature. Appends what it did to CUTS.tsv. */
object Cut {
  def main(a: Array[String]): Unit = {
    val errs = scala.io.Source.stdin.getLines().map(_.split("\t", 3)).toList.groupBy(_(0))
    val log = new java.io.FileWriter(a(0), true)
    for ((f, es) <- errs) {
      val path = Paths.get(f); val text = Files.readString(path)
      implicit val d: Dialect = dialects.Scala213Source3
      val tree = dialects.Scala213(text).parse[Source].toOption.orElse(d(text).parse[Source].toOption).getOrElse(sys.error("can't parse " + f))
      // (start, end, replacement, kind, name)
      val edits = es.flatMap { e =>
        val o = e(1).toInt
        def in(t: Tree) = t.pos.start <= o && o <= t.pos.end
        def path(t: Tree): List[Tree] = t :: t.children.find(c => c.pos.start < c.pos.end && in(c)).map(path).getOrElse(Nil)
        val p = path(tree); 
        val withParents = p.zip(null :: p)
        def member(par: Tree) = par match { case _: Template | _: Pkg | _: Pkg.Body | _: Source | _: Template.Body => true; case _ => false }
        def cutBody(b: Tree, n: String) = if (b.syntax == "???") None else Some((b.pos.start, b.pos.end, "???", "body", n))
        def whole(t: Tree, n: String) = Some((t.pos.start, t.pos.end, "", "member", n))
        val inner = withParents.reverse.collectFirst(Function.unlift { case (t, par) => t match {
          case i: Importer => 
            val sel = p.collectFirst { case s: Importee => s }
            Some((if (i.importees.size > 1 && sel.nonEmpty) { val s = sel.get; (s.pos.start, s.pos.end, "", "importee", s.syntax) } else { val im = p.collectFirst { case x: Import => x }.get; (im.pos.start, im.pos.end, "", "import", im.syntax) }))
          case x: Defn.Def if member(par) => (if (in(x.body) && x.decltpe.nonEmpty) cutBody(x.body, x.name.value) else None).orElse(whole(x, x.name.value))
          case x: Defn.Val if member(par) => (if (in(x.rhs) && x.decltpe.nonEmpty) cutBody(x.rhs, x.pats.toString) else None).orElse(whole(x, x.pats.toString))
          case x: Defn.Var if member(par) => whole(x, x.pats.toString)
          case x: Decl if member(par) => whole(x, x.syntax.take(40))
          case x: Defn.Type if member(par) => whole(x, x.name.value)
          case x: Ctor.Secondary => whole(x, "this")
          case x: Defn.Class if !in(x.templ) || !x.templ.body.stats.exists(in) => whole(x, x.name.value)
          case x: Defn.Trait if !in(x.templ) || !x.templ.body.stats.exists(in) => whole(x, x.name.value)
          case x: Defn.Object if !in(x.templ) || !x.templ.body.stats.exists(in) => whole(x, x.name.value)
          case x: Term if member(par) => whole(x, "statement")
          case _ => None } })
        if (inner.isEmpty) println(s"NO CUT $f:$o ${e(2)}")
        inner.map(_ -> e(2))
      }
      // outermost wins
      val chosen = edits.distinctBy(_._1).sortBy(x => (x._1._1, -x._1._2)).foldLeft(List.empty[((Int, Int, String, String, String), String)]) { (acc, e) => if (acc.headOption.exists(_._1._2 > e._1._1)) acc else e :: acc }
      var out = text
      for (((s, e, r, k, n), m) <- chosen) {
        var end = e
        if (k == "importee") { val rest = out.substring(end).takeWhile(c => c == ' ' || c == '\n'); if (out.charAt(end + rest.length) == ',') end += rest.length + 1 }
        log.write(List(f, k, n.replace("\n", " "), text.substring(s, e).count(_ == '\n') + 1, m.replace("\n", " ").take(140)).mkString("", "\t", "\n"))
        out = out.substring(0, s) + r + out.substring(end)
      }
      Files.writeString(path, out)
    }
    log.close()
  }
}
