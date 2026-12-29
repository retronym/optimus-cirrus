package probe
import scala.tools.asm.*, tree.*
import scala.jdk.CollectionConverters.*
/** Compares @loom metadata with the bytecode it describes, the way the agent reads it. args: class directories. */
object CheckLoom:
  def main(args: Array[String]): Unit =
    val classes = args.toList.flatMap(d => scala.util.Using.resource(java.nio.file.Files.walk(java.nio.file.Paths.get(d)))(_.iterator.asScala.filter(_.toString.endsWith(".class")).toList)).map { p =>
      val c = new ClassNode; new ClassReader(java.nio.file.Files.readAllBytes(p)).accept(c, 0); c.name -> c }.toMap
    def ups(n: String): List[ClassNode] = classes.get(n).toList.flatMap(c => c :: (c.superName :: c.interfaces.asScala.toList).flatMap(ups))
    // dotc expands the name of a private member that another class uses. The agent undoes that too.
    def clean(owner: String, m: String) = m.stripPrefix(owner.replace('/', '$') + "$$")
    def isNode(owner: String, m: String, d: String) = Type.getReturnType(d) != Type.VOID_TYPE && !m.contains("super$") && !m.endsWith("$queued") && !m.endsWith("$newNode") &&
      ups(owner).exists(_.methods.asScala.exists(q => (q.name == m + "$queued" || q.name == clean(owner, m) + "$queued") && Type.getArgumentTypes(q.desc).sameElements(Type.getArgumentTypes(d))))
    var calls, bad, lambdas = 0
    // Mirror classes only hold forwarders for a module, and foo$ is the static form of a trait method foo.
    def metadata(c: ClassNode) = Option(c.invisibleAnnotations).toList.flatMap(_.asScala).filter(_.desc == "Lopt/loom;")
      .flatMap(a => Option(a.values).toList.flatMap(_.asScala.grouped(2).map(x => x(0).toString -> x(1).asInstanceOf[java.util.List[Any]].asScala.toList))).toMap
    def listedNodes(c: ClassNode) =
      var owner = ""; metadata(c).getOrElse("nodes", Nil).map(_.toString).flatMap(s => if s.contains('/') then { owner = s; Nil } else List(owner -> s)).toSet
    // The agent queues every call that is listed, which gives invalid bytecode for one that leaves no value.
    for c <- classes.values; listed = listedNodes(c); m <- c.methods.asScala; case i: MethodInsnNode <- m.instructions.iterator.asScala if listed((i.owner, i.name)) do
      def fail(why: String) = { bad += 1; println(s"  ${c.name}.${m.name}: @loom lists ${i.name}, which $why") }
      if Type.getReturnType(i.desc) == Type.VOID_TYPE then fail("returns no value")
      else if classes.contains(i.owner) && !ups(i.owner).exists(_.methods.asScala.exists(_.name == clean(i.owner, i.name) + "$queued")) then fail("has no $queued method that the agent can find")
    for c <- classes.values if !classes.contains(c.name + "$") do
      val kv = metadata(c); val listed = listedNodes(c)
      val used = (for m <- c.methods.asScala if !m.name.endsWith("$"); i <- m.instructions.iterator.asScala.collect { case i: MethodInsnNode => i } if !i.name.contains("inline$") && isNode(i.owner, i.name, i.desc) yield (i.owner, i.name)).toSet
      val own = c.methods.asScala.map(_.name).toSet
      calls += used.size
      for x <- used -- listed do { bad += 1; println(s"  ${c.name}: call $x is not in @loom") }
      for x <- listed -- used do println(s"  ${c.name}: @loom lists $x, no such call")
      for l <- kv.getOrElse("lambdas", Nil).map(_.toString) do { lambdas += 1; if !own(l) then { bad += 1; println(s"  ${c.name}: lambda $l is not a method") } }
      for m <- c.methods.asScala if own(m.name + "$queued") && (m.access & (Opcodes.ACC_BRIDGE | Opcodes.ACC_STATIC)) == 0 && !m.name.contains("super$") && !m.name.contains("inline$") do
        if !Option(m.visibleAnnotations).exists(_.asScala.exists(_.desc == "Lopt/nodeA;")) then { bad += 1; println(s"  ${c.name}.${m.name}: no @nodeA on the method") }
    println(s"loom metadata: $calls node calls, $lambdas lambdas, $bad mismatches")
