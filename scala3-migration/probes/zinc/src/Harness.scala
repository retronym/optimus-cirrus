package zincprobe

import java.io.File
import java.net.URLClassLoader
import java.nio.file.{Files, Path, Paths}
import java.util.Optional
import java.util.function.Supplier
import sbt.internal.inc.{Analysis, FileAnalysisStore, IncrementalCompilerImpl, Locate, MappedFileConverter, ScalaInstance, Stamps, ZincUtil}
import xsbti.{Logger => XLogger, Problem, Reporter, Severity, VirtualFile}
import xsbti.compile.{AnalysisContents, AnalysisStore, ClasspathOptionsUtil, CompileAnalysis, CompileOrder, CompilerCache, DefinesClass, IncOptions, PerClasspathEntryLookup, PreviousResult}
import scala.jdk.CollectionConverters._
import scala.tools.asm.{Attribute, ClassReader, ClassVisitor, ClassWriter, Opcodes}

/** One version of the sources. Paths start with the module's name. Modules sort upstream first. */
final case class Step(files: Map[String, String], args: List[String] = Nil) {
  def modules: List[String] = files.keys.map(_.takeWhile(_ != '/')).toList.distinct.sorted
}

/** `minimal`: the files the last step has to recompile. Anything beyond that is over-compilation. */
final case class Case(name: String, link: String, steps: List[Step], minimal: Set[String] = Set.empty, plugin: Boolean = false, opts: List[String] = Nil)

final case class Outcome(result: String, recompiled: Set[String], names: List[String], classes: Map[String, Int])

/** Runs Zinc with one compiler version. */
final class Harness(version: String, compilerJars: List[File], pipelining: Boolean, cp: List[Path], plugin: List[String]) {
  private val (bridge, scalaJars) = compilerJars.partition(_.getName.contains("sbt-bridge"))
  private val libs = scalaJars.filter(f => f.getName.startsWith("scala3-library") || f.getName.startsWith("scala-library"))
  private val libLoader = new URLClassLoader(libs.map(_.toURI.toURL).toArray, ClassLoader.getPlatformClassLoader)
  private object Xsbti extends ClassLoader(ClassLoader.getPlatformClassLoader) {
    override def findClass(n: String): Class[_] = if (n.startsWith("xsbti.")) classOf[XLogger].getClassLoader.loadClass(n) else throw new ClassNotFoundException(n)
  }
  private val compLoader = new URLClassLoader(scalaJars.map(_.toURI.toURL).toArray, Xsbti)
  private val instance = new ScalaInstance(version, compLoader, compLoader, libLoader, libs.toArray, scalaJars.toArray, scalaJars.toArray, Some(version))
  // By default Zinc recompiles everything once half of the sources are invalid, which hides under-compilation in small projects.
  private val incOptions = IncOptions.of().withPipelining(pipelining).withRecompileAllFraction(1.0)
  private val inc = new IncrementalCompilerImpl
  private val compilers = ZincUtil.compilers(instance, ClasspathOptionsUtil.auto, None, ZincUtil.scalaCompiler(instance, bridge.head))
  private def opt[T](o: Optional[T]): Option[T] = if (o.isPresent) Some(o.get) else None

  private def files(p: Path, exts: String*): List[Path] = if (!Files.exists(p)) Nil else {
    val s = Files.walk(p); try s.iterator.asScala.filter(f => exts.exists(f.toString.endsWith)).toList.sortBy(_.toString) finally s.close()
  }

  private def compile(dir: Path, m: String, upstream: List[String], c: Case): Either[String, (Set[String], List[String])] = {
    val src = dir.resolve("src/" + m); val conv = new MappedFileConverter(Map.empty, true)
    def out(x: String) = dir.resolve("classes/" + x); def early(x: String) = dir.resolve("early/" + x + ".jar")
    def store(x: String, e: Boolean): AnalysisStore = { val p = dir.resolve((if (e) "early-analysis/" else "analysis/") + x + ".zip"); Files.createDirectories(p.getParent); FileAnalysisStore.binary(p.toFile) }
    Files.createDirectories(out(m)); Files.createDirectories(early(m).getParent)
    val names = List.newBuilder[String]; val problems = List.newBuilder[Problem]
    val log = new XLogger {
      def error(s: Supplier[String]) = (); def warn(s: Supplier[String]) = (); def info(s: Supplier[String]) = (); def trace(s: Supplier[Throwable]) = ()
      def debug(s: Supplier[String]) = { val t = s.get; if (t.contains("NamesChange(")) names.synchronized(names += t.trim) }
    }
    def seen: List[Problem] = problems.synchronized(problems.result())
    def add(p: Problem): Unit = problems.synchronized(problems += p)
    val reporter = new Reporter {
      def reset() = (); def printSummary() = (); def hasWarnings = false; def comment(p: xsbti.Position, s: String) = ()
      def hasErrors = seen.exists(_.severity == Severity.Error)
      def problems(): Array[Problem] = seen.toArray
      def log(p: Problem) = add(p)
    }
    val lookup = new PerClasspathEntryLookup {
      def analysis(e: VirtualFile): Optional[CompileAnalysis] = {
        val p = conv.toPath(e)
        upstream.find(u => p == out(u) || p == early(u)).flatMap(u => opt(store(u, p == early(u)).get)) match { case Some(a) => Optional.of(a.getAnalysis); case None => Optional.empty() }
      }
      def definesClass(e: VirtualFile): DefinesClass = Locate.definesClass(e)
    }
    val setup = inc.setup(lookup, false, dir.resolve("analysis/" + m), CompilerCache.fresh, incOptions, reporter, None,
      if (pipelining) Some(store(m, true)) else None, Array.empty)
    def vf(p: Path): VirtualFile = conv.toVirtualFile(p)
    val classpath = out(m) :: upstream.reverse.map(u => if (pipelining && Files.exists(early(u))) early(u) else out(u)) ++ cp ++ libs.map(_.toPath)
    val opts = (if (version.startsWith("2.")) Nil else List("-color:never")) ++ c.opts ++ (if (c.plugin) plugin else Nil) ++ (if (pipelining) List("-Ypickle-java", "-Ypickle-write", early(m).toString) else Nil)
    val prev = opt(store(m, false).get)
    val in = inc.inputs(classpath.map(vf).toArray, files(src, ".scala", ".java").map(vf).toArray, out(m), if (pipelining) Some(early(m)) else None, opts.toArray, Array.empty, 100,
      Array.empty, CompileOrder.Mixed, compilers, setup, PreviousResult.of(prev.map(p => Optional.of(p.getAnalysis)).getOrElse(Optional.empty()), prev.map(p => Optional.of(p.getMiniSetup)).getOrElse(Optional.empty())),
      Optional.empty(), conv, Stamps.timeWrapBinaryStamps(conv))
    val start = System.currentTimeMillis
    try {
      val r = inc.compile(in, log)
      if (r.hasModified) store(m, false).set(AnalysisContents.create(r.analysis, r.setup))
      val a = r.analysis.asInstanceOf[Analysis]
      val done = for (s <- a.relations.allSources.toSet[xsbti.VirtualFileRef]; c <- a.relations.classNames(s); x <- a.apis.internal.get(c) if x.compilationTimestamp >= start)
        yield m + "/" + src.relativize(conv.toPath(s))
      Right((done.toSet, names.result()))
    } catch { case _: xsbti.CompileFailed => Left(seen.filter(_.severity == Severity.Error).map(_.message.linesIterator.next()).distinct.sorted.mkString("; ")) }
  }

  private def write(dir: Path, step: Step): Unit = {
    val root = dir.resolve("src")
    for (f <- files(root, ".scala", ".java") if !step.files.contains(root.relativize(f).toString)) Files.delete(f)
    for ((f, text) <- step.files) { val p = root.resolve(f); Files.createDirectories(p.getParent); if (!Files.exists(p) || Files.readString(p) != text) Files.writeString(p, text) }
  }

  /** Classfiles without the TASTY attribute, whose UUID covers positions. */
  private def hashes(dir: Path): Map[String, Int] = files(dir, ".class").map { f =>
    val w = new ClassWriter(0)
    new ClassReader(Files.readAllBytes(f)).accept(new ClassVisitor(Opcodes.ASM9, w) { override def visitAttribute(a: Attribute) = if (a.`type` != "TASTY") super.visitAttribute(a) }, 0)
    dir.relativize(f).toString -> java.util.Arrays.hashCode(w.toByteArray)
  }.toMap

  def build(dir: Path, step: Step, c: Case): Outcome = {
    write(dir, step)
    val ms = step.modules; var done = Set.empty[String]; var names = List.empty[String]; var err: Option[String] = None
    for (m <- ms if err.isEmpty) compile(dir, m, ms.takeWhile(_ != m), c) match { case Left(e) => err = Some(e); case Right((d, n)) => done ++= d; names ++= n }
    val outs = ms.map(m => dir.resolve("classes/" + m))
    Outcome(err.map("error: " + _).getOrElse(run(outs ++ cp, outs, step.args)), done, names, if (err.isEmpty) hashes(dir.resolve("classes")) else Map.empty)
  }

  /** Calls `Main.out: String` if there is one, else the only `main` method. */
  private def run(all: List[Path], outs: List[Path], args: List[String]): String = {
    val l = new URLClassLoader(all.map(_.toUri.toURL).toArray, libLoader)
    def main = outs.flatMap(o => files(o, ".class").map(f => o.relativize(f).toString.stripSuffix(".class").replace('/', '.'))).filterNot(_.endsWith("$")).flatMap { n =>
      try Some(l.loadClass(n).getMethod("main", classOf[Array[String]])).filter(m => java.lang.reflect.Modifier.isStatic(m.getModifiers)) catch { case _: Throwable => None }
    }.headOption
    try try String.valueOf(l.loadClass("Main").getMethod("out").invoke(null))
    catch { case _: NoSuchMethodException | _: ClassNotFoundException => main.fold("compiles")(m => { m.invoke(null, args.toArray); "runs" }) }
    catch { case t: Throwable => var c = t; while (c.getCause != null) c = c.getCause; "throws " + c.toString.linesIterator.next() }
    finally l.close()
  }
}

object Harness {
  private def clean(p: Path): Unit = if (Files.exists(p)) { val s = Files.walk(p); try s.iterator.asScala.toList.reverse.foreach(Files.delete) finally s.close() }

  /** args: work dir, version, classpath file, mode (all | first | second), name filter. `first` and `second` split the build over two JVMs. */
  def main(args: Array[String]): Unit = {
    val stdout = System.out; System.setOut(new java.io.PrintStream(java.io.OutputStream.nullOutputStream())) // the programs print
    val root = Paths.get(args(0)); val jars = Files.readAllLines(Paths.get(args(2))).asScala.map(new File(_)).toList; val mode = args(3)
    val h = new Harness(args(1), jars, sys.props.contains("probe.pipelining"), sys.props.get("probe.cp").toList.flatMap(_.split(":")).filter(_.nonEmpty).map(Paths.get(_)), sys.props.get("probe.plugin").toList.map("-Xplugin:" + _))
    val cases = ((if (args(1).startsWith("2.")) Cases.scala2 else Cases.ours) ++ sys.props.get("probe.scripted").toList.flatMap(p => Cases.scripted(Paths.get(p)))).filter(c => (args.lift(4).getOrElse("").r.findFirstIn(c.name).isDefined) && (!c.plugin || sys.props.contains("probe.plugin")))
    val pool = java.util.concurrent.Executors.newFixedThreadPool(sys.props.getOrElse("probe.threads", "6").toInt)
    val fs = cases.map(c => pool.submit(() => {
      val d = root.resolve(c.name.replaceAll("[^A-Za-z0-9]+", "-"))
      try {
        if (mode != "second") clean(d)
        val todo = mode match { case "first" => c.steps.init; case "second" => c.steps.takeRight(1); case _ => c.steps }
        var first = mode != "second"
        val rs = todo.zipWithIndex.map { case (s, i) =>
          val o = h.build(d.resolve("inc"), s, c)
          if (first) { first = false; s"start: ${o.result}" -> "" } else { // the build before the edit
            clean(d.resolve("clean")); val f = h.build(d.resolve("clean"), s, c)
            val over = if (i == todo.size - 1 && c.minimal.nonEmpty) o.recompiled -- c.minimal else Set.empty
            val stale = f.classes.collect { case (k, v) if !o.classes.get(k).contains(v) => k }.toList.sorted
            val bothRejected = o.result.startsWith("error:") && f.result.startsWith("error:")
            if (o.result != f.result && !bothRejected) s"incremental: ${o.result.take(170)} | clean: ${f.result.take(170)}" -> "UNDER"
            else if (stale.nonEmpty && f.classes.nonEmpty) s"bytecode differs from a clean build: ${stale.take(6).mkString(" ")}" -> "stale"
            else if (over.nonEmpty) ("also recompiled " + over.toList.sorted.mkString(" ") + (if (sys.props.contains("probe.names")) o.names.map("\n         " + _.take(300)).mkString else "")) -> "over"
            else f.result.take(80) -> "ok"
          }
        }
        if (mode == "first") "" else {
          val worst = List("UNDER", "stale", "over").flatMap(v => rs.find(_._2 == v)).headOption.getOrElse(rs.last)
          val bad = if (mode == "all" && c.steps.head.files.nonEmpty && rs.head._1.startsWith("start: error")) " !! first build failed: " + rs.head._1 else ""
          f"${worst._2}%-6s ${c.name}%-56s ${worst._1}$bad"
        }
      } catch { case t: Throwable => f"CRASH  ${c.name}%-56s " + t.toString.take(300) + t.getStackTrace.take(5).mkString("\n   ", "\n   ", "") }
    }))
    fs.map(_.get).filter(_.nonEmpty).foreach(stdout.println(_)); pool.shutdown()
  }
}
