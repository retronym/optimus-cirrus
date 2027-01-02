package zincprobe
import java.nio.file.{Files, Path}
import scala.jdk.CollectionConverters._

object Cases {
  private def edit(base: Map[String, String], changes: (String, String)*): List[Step] = List(Step(base), Step((base ++ changes).filter(_._2 != null)))
  private def c(name: String, link: String, base: Map[String, String], minimal: Set[String], changes: (String, String)*) = Case(name, link, edit(base, changes: _*), minimal)

  private val macroUser = "object Main { def out: String = M.m }"
  private def macroDef(body: String) = s"import scala.quoted.*\nobject M { inline def m: String = $${ impl }; def impl(using Quotes): Expr[String] = $body }"
  private val fieldsMacro = """import scala.quoted.*
    object M {
      inline def fields[T]: String = ${ impl[T] }
      def impl[T: Type](using Quotes): Expr[String] = { import quotes.reflect.*
        def show(t: TypeRepr, depth: Int): String = t.typeSymbol.caseFields.map(f => f.name + (if (depth == 0) "" else "(" + show(t.memberType(f), depth - 1) + ")")).mkString(",")
        Expr(show(TypeRepr.of[T], 1)) }
      inline def anns[T]: String = ${ annsImpl[T] }
      def annsImpl[T: Type](using Quotes): Expr[String] = { import quotes.reflect.*
        Expr(TypeRepr.of[T].typeSymbol.declaredMethods.filter(_.annotations.exists(_.tpe.typeSymbol.name == "node")).map(_.name).sorted.mkString(",")) }
    }"""
  private val mirrors = """import scala.deriving.Mirror
    import scala.compiletime.*
    object Mir {
      inline def labels[T](using m: Mirror.Of[T]): String = constValueTuple[m.MirroredElemLabels].toList.mkString(",")
      inline def label[T](x: T)(using m: Mirror.SumOf[T]): String = constValueTuple[m.MirroredElemLabels].toList(m.ordinal(x)).toString
    }"""
  private val main = "a/Main.scala"
  private def one(name: String, link: String, before: String, after: String, client: String, minimal: Set[String] = Set.empty) =
    c(name, link, Map("a/A.scala" -> before, main -> s"object Main { def out: String = { $client } }"), minimal, "a/A.scala" -> after)

  def ours: List[Case] = List(
    one("control body edit", "", "object A { def f: Int = 1 }", "object A { def f: Int = 2 }", "A.f.toString", Set("a/A.scala")),
    one("control signature edit", "", "object A { def f: Int = 1 }", "object A { def f: Long = 2 }", "A.f.toString", Set("a/A.scala", main)),

    // inline methods
    one("inline body", "", "object A { inline def f: Int = 1 }", "object A { inline def f: Int = 2 }", "A.f.toString"),
    one("inline calls inline", "scala3 PR 27839", "object A { inline def f: Int = g + 1; inline def g: Int = 1 }", "object A { inline def f: Int = g + 1; inline def g: Int = 5 }", "A.f.toString"),
    c("inline calls inline, other file", "", Map("a/A.scala" -> "object A { inline def f: Int = B.g + 1 }", "a/B.scala" -> "object B { inline def g: Int = 1 }", main -> "object Main { def out: String = A.f.toString }"), Set.empty, "a/B.scala" -> "object B { inline def g: Int = 5 }"),
    c("inline calls inline, other modules", "", Map("a/B.scala" -> "object B { inline def g: Int = 1 }", "b/A.scala" -> "object A { inline def f: Int = B.g + 1 }", "c/Main.scala" -> "object Main { def out: String = A.f.toString }"), Set.empty, "a/B.scala" -> "object B { inline def g: Int = 5 }"),
    one("inline calls private method, result type", "", "object A { inline def f: String = p.toString; private def p: Int = 1 }", "object A { inline def f: String = p.toString; private def p: Long = 2 }", "A.f"),
    one("inline literal constant", "", "object A { inline val k = 1 }", "object A { inline val k = 2 }", "A.k.toString"),
    one("inline overload chosen in the body", "", "object A { def g(x: Any) = 1; inline def f: Int = g(3) }", "object A { def g(x: Any) = 1; def g(x: Int) = 2; inline def f: Int = g(3) }", "A.f.toString"),
    c("inline condition calls a macro (Logger)", "Logger.scala", Map(
      "a/LM.scala" -> "import scala.quoted.*\nobject LM { inline def isLit(inline s: String): Boolean = ${ impl('s) }; def impl(s: Expr[String])(using Quotes): Expr[Boolean] = Expr(s.value.isDefined) }",
      "b/L.scala" -> "class L(j: StringBuilder) { val javaLogger = j; def on: Boolean = false; inline def info(inline m: String): Unit = inline if (LM.isLit(m)) javaLogger.append(m) else if (on) javaLogger.append(m) }",
      "c/Main.scala" -> "object Main { def out: String = { val b = new StringBuilder; val l = new L(b); val x = 1; l.info(\"lit\"); l.info(s\"int$x\"); b.toString } }"), Set.empty,
      "a/LM.scala" -> "import scala.quoted.*\nobject LM { inline def isLit(inline s: String): Boolean = ${ impl('s) }; def impl(s: Expr[String])(using Quotes): Expr[Boolean] = Expr(true) }"),
    c("inline condition calls a macro in its own file (Logger)", "Logger.scala", Map("b/L.scala" -> "import scala.quoted.*\nobject LM { inline def isLit(inline s: String): Boolean = ${ impl('s) }; def impl(s: Expr[String])(using Quotes): Expr[Boolean] = Expr(s.value.isDefined) }\nclass L(j: StringBuilder) { val javaLogger = j; def on: Boolean = false; inline def info(inline m: String): Unit = inline if (LM.isLit(m)) javaLogger.append(m) else if (on) javaLogger.append(m) }",
      "c/Main.scala" -> "object Main { def out: String = { val b = new StringBuilder; val l = new L(b); val x = 1; l.info(\"lit\"); l.info(s\"int$x\"); b.toString } }"), Set.empty,
      "b/L.scala" -> "import scala.quoted.*\nobject LM { inline def isLit(inline s: String): Boolean = ${ impl('s) }; def impl(s: Expr[String])(using Quotes): Expr[Boolean] = Expr(true) }\nclass L(j: StringBuilder) { val javaLogger = j; def on: Boolean = false; inline def info(inline m: String): Unit = inline if (LM.isLit(m)) javaLogger.append(m) else if (on) javaLogger.append(m) }"),
    c("inline method body, other module (Logger)", "Logger.scala", Map(
      "b/L.scala" -> "class L(j: StringBuilder) { val javaLogger = j; def on: Boolean = false; inline def info(inline m: String): Unit = if (on) javaLogger.append(m) }",
      "c/Main.scala" -> "object Main { def out: String = { val b = new StringBuilder; val l = new L(b); l.info(\"x\"); b.toString } }"), Set.empty,
      "b/L.scala" -> "class L(j: StringBuilder) { val javaLogger = j; def on: Boolean = false; inline def info(inline m: String): Unit = if (!on) javaLogger.append(m) }"),

    // macros
    c("macro implementation, same module", "", Map("a/M.scala" -> macroDef("Expr(\"1\")"), main -> macroUser), Set.empty, "a/M.scala" -> macroDef("Expr(\"2\")")),
    c("macro implementation, other module", "", Map("a/M.scala" -> macroDef("Expr(\"1\")"), "b/Main.scala" -> macroUser), Set.empty, "a/M.scala" -> macroDef("Expr(\"2\")")),
    c("macro helper, same module", "", Map("a/H.scala" -> "object H { def h: String = \"1\" }", "a/M.scala" -> macroDef("Expr(H.h)"), "b/Main.scala" -> macroUser), Set.empty, "a/H.scala" -> "object H { def h: String = \"2\" }"),
    c("macro helper of a helper, same module", "", Map("a/G.scala" -> "object G { def g: String = \"1\" }", "a/H.scala" -> "object H { def h: String = G.g }", "a/M.scala" -> macroDef("Expr(H.h)"), "b/Main.scala" -> macroUser), Set.empty, "a/G.scala" -> "object G { def g: String = \"2\" }"),
    c("macro helper, own module", "", Map("a/H.scala" -> "object H { def h: String = \"1\" }", "b/M.scala" -> macroDef("Expr(H.h)"), "c/Main.scala" -> macroUser), Set.empty, "a/H.scala" -> "object H { def h: String = \"2\" }"),
    c("macro splice in another object", "", Map("a/I.scala" -> "import scala.quoted.*\nobject I { def impl(using Quotes): Expr[String] = Expr(\"1\") }", "a/M.scala" -> "object M { inline def m: String = ${ I.impl } }", "b/Main.scala" -> macroUser), Set.empty, "a/I.scala" -> "import scala.quoted.*\nobject I { def impl(using Quotes): Expr[String] = Expr(\"2\") }"),
    c("macro reads fields of its type argument", "scala3 issue 23783", Map("a/M.scala" -> fieldsMacro, "b/P.scala" -> "case class P(x: Int)", "b/Main.scala" -> "object Main { def out: String = M.fields[P] }"), Set.empty, "b/P.scala" -> "case class P(x: Int, y: Int)"),
    c("macro reads fields of a field's type", "", Map("a/M.scala" -> fieldsMacro, "b/Q.scala" -> "case class Q(a: Int)", "b/P.scala" -> "case class P(x: Q)", "b/Main.scala" -> "object Main { def out: String = M.fields[P] }"), Set.empty, "b/Q.scala" -> "case class Q(a: Int, b: Int)"),
    c("macro reads annotations of its type argument", "", Map("a/M.scala" -> fieldsMacro, "a/N.scala" -> "class node extends scala.annotation.StaticAnnotation", "b/P.scala" -> "class P { @node def x: Int = 1; def y: Int = 2 }", "b/Main.scala" -> "object Main { def out: String = M.anns[P] }"), Set.empty, "b/P.scala" -> "class P { @node def x: Int = 1; @node def y: Int = 2 }"),
    c("macro sees the type through inference", "", Map("a/M.scala" -> (fieldsMacro + "\nobject N { inline def of[T](t: T): String = M.fields[T] }"), "b/P.scala" -> "case class P(x: Int)", "b/V.scala" -> "object V { val v = P(1) }".replace("P(1)", "Mk.mk"), "b/Mk.scala" -> "object Mk { def mk: P = null }", "b/Main.scala" -> "object Main { def out: String = N.of(V.v) }"), Set.empty, "b/P.scala" -> "case class P(x: Int, y: Int)"),

    // mirrors, enums, sealed hierarchies
    c("mirror of a case class", "", Map("a/Mir.scala" -> mirrors, "a/P.scala" -> "case class P(x: Int)", main -> "object Main { def out: String = Mir.labels[P] }"), Set.empty, "a/P.scala" -> "case class P(y: Int)"),
    c("enum cases reordered", "scala3 issue 27808", Map("a/Mir.scala" -> mirrors, "a/E.scala" -> "enum E { case X, Y }", main -> "object Main { def out: String = Mir.label[E](E.X) }"), Set.empty, "a/E.scala" -> "enum E { case Y, X }"),
    Case("sealed child added, match on a field", "scala3 issue 27890", edit(Map("a/S.scala" -> "sealed trait S; case class SA(v: Int) extends S; case class SB(v: Int) extends S; object All { def all: List[S] = List(SB(1)) }", "a/W.scala" -> "case class W(v: S); object Wrap { def wrapped: W = W(All.all.last) }", main -> "object Main { def out: String = Wrap.wrapped match { case W(_: SA) => \"a\"; case W(_: SB) => \"b\" } }"), "a/S.scala" -> "sealed trait S; case class SA(v: Int) extends S; case class SB(v: Int) extends S; case class SC(v: Int) extends S; object All { def all: List[S] = List(SB(1), SC(1)) }"), opts = List("-Werror")),
    one("extractor's result class changes", "scala3 issue 27925", "case class P(a: Int, b: Int)\nobject E { def unapply(x: Int): Option[P] = Some(P(x, x)) }", "case class P(a: Long, b: Int)\nobject E { def unapply(x: Int): Option[P] = Some(P(x, x)) }", "1 match { case E(col, row) => (col + row).toString }"),
    c("extractor's result class changes, other file", "scala3 issue 27925", Map("a/P.scala" -> "case class P(a: Int, b: Int)", "a/E.scala" -> "object E { def unapply(x: Int): Option[P] = Some(P(x, x)) }", main -> "object Main { def out: String = 1 match { case E(col, row) => (col + row).toString } }"), Set.empty, "a/P.scala" -> "case class P(a: Long, b: Int)"),

    // creator applications, extensions, top level, exports
    one("companion apply added", "scala3 issue 27916", "class C(val x: Int)\nobject C", "class C(val x: Int)\nobject C { def apply(x: Int): C = new C(x + 100) }", "C(1).x.toString"),
    one("companion apply removed", "scala3 issue 27916", "class C(val x: Int)\nobject C { def apply(x: Int): C = new C(x + 100) }", "class C(val x: Int)\nobject C", "C(1).x.toString"),
    one("extension becomes a plain method", "scala3 issue 27910", "object A { extension (x: Int) def foo: Int = x }", "object A { def foo(x: Int): Int = x }", "import A.*; 1.foo.toString"),
    c("extension moves to another object", "scala3 issue 13085", Map("a/A.scala" -> "package p\nextension (x: Int) def foo: Int = x", "a/B.scala" -> "package p\nobject Z", main -> "import p.*\nobject Main { def out: String = 1.foo.toString }"), Set.empty, "a/A.scala" -> "package p\nobject Y", "a/B.scala" -> "package p\nextension (x: Int) def foo: Int = x + 1"),
    c("top-level definition moves file", "scala3 issue 18447", Map("a/A.scala" -> "package p\ndef foo: Int = 1", "a/B.scala" -> "package p\nobject Z", main -> "object Main { def out: String = p.foo.toString }"), Set.empty, "a/A.scala" -> "package p\nobject Y", "a/B.scala" -> "package p\ndef foo: Int = 2"),
    c("top-level definition moves file, other module", "", Map("a/A.scala" -> "package p\ndef foo: Int = 1", "a/B.scala" -> "package p\nobject Z", "b/Main.scala" -> "object Main { def out: String = p.foo.toString }"), Set.empty, "a/A.scala" -> "package p\nobject Y", "a/B.scala" -> "package p\ndef foo: Int = 2"),
    c("top-level definition's file renamed", "", Map("a/A.scala" -> "package p\ndef foo: Int = 1", main -> "object Main { def out: String = p.foo.toString }"), Set.empty, "a/A.scala" -> null, "a/B.scala" -> "package p\ndef foo: Int = 1"),
    c("top-level definition duplicated", "scala3 issue 22804", Map("a/A.scala" -> "package p\ndef foo: Int = 1", "a/B.scala" -> "package p\nobject Z", main -> "object Main { def out: String = p.foo.toString }"), Set.empty, "a/B.scala" -> "package p\ndef foo: Int = 2"),
    c("wildcard export gains a member", "scala3 issue 18216", Map("a/A.scala" -> "class A { def f: Int = 1 }", "a/E.scala" -> "object E { val a = new A; export a.* }", main -> "object Main { def out: String = { def g(x: Any) = \"outer\"; import E.*; f.toString } }"), Set.empty, "a/A.scala" -> "class A { def f: Long = 2; def g: Int = 1 }"),
    c("wildcard export gains a member, other module", "scala3 issue 18216", Map("a/A.scala" -> "class A { def f: Int = 1 }", "b/E.scala" -> "object E { val a = new A; export a.* }", "c/Main.scala" -> "object Main { def out: String = E.f.toString }"), Set.empty, "a/A.scala" -> "class A { def f: Long = 2 }"),
    c("named export's target changes type", "", Map("a/A.scala" -> "class A { def f: Int = 1 }", "a/E.scala" -> "object E { val a = new A; export a.f }", main -> "object Main { def out: String = E.f.toString }"), Set.empty, "a/A.scala" -> "class A { def f: Long = 2 }"),

    // types
    c("opaque type's right-hand side", "", Map("a/O.scala" -> "object O { opaque type T = Int; def mk: T = 1; def show(t: T): String = t.toString }", main -> "object Main { def out: String = O.show(O.mk) }"), Set.empty, "a/O.scala" -> "object O { opaque type T = Long; def mk: T = 1; def show(t: T): String = t.toString }"),
    c("opaque type used in another object's signature", "", Map("a/O.scala" -> "object O { opaque type T = Int; def mk: T = 1 }", "a/U.scala" -> "object U { def id(t: O.T): O.T = t }", main -> "object Main { def out: String = U.id(null.asInstanceOf[O.T]).toString }"), Set.empty, "a/O.scala" -> "object O { opaque type T = Long; def mk: T = 1 }"),
    one("match type case", "", "object A { type M[X] = X match { case Int => String; case String => Int }; def f[X](x: X): M[X] = null.asInstanceOf[M[X]] }", "object A { type M[X] = X match { case Int => Option[Int]; case String => Int }; def f[X](x: X): M[X] = null.asInstanceOf[M[X]] }", "val x: String = A.f(1); String.valueOf(x)"),
    c("match type case, through a method in another file", "scala3 issue 22684", Map("a/T.scala" -> "object T { type M[X] = X match { case Int => String } }", "a/A.scala" -> "object A { def f[X](x: X): T.M[X] = null.asInstanceOf[T.M[X]] }", main -> "object Main { def out: String = { val x = A.f(1); val y: String = x; String.valueOf(y) } }"), Set.empty, "a/T.scala" -> "object T { type M[X] = X match { case Int => Option[Int] } }"),
    one("type of a refinement's member", "", "object A { class S extends Selectable { def selectDynamic(n: String): Any = 1 }; def r: S { val m: Int } = new S().asInstanceOf[S { val m: Int }] }", "object A { class S extends Selectable { def selectDynamic(n: String): Any = \"s\" }; def r: S { val m: String } = new S().asInstanceOf[S { val m: String }] }", "val x = A.r.m; x.toString"),
    one("only a refinement's member changes", "", "object A { class S extends Selectable { def selectDynamic(n: String): Any = 1 }; def r: S { val m: Int } = ??? }", "object A { class S extends Selectable { def selectDynamic(n: String): Any = 1 }; def r: S { val m: String } = ??? }", "def f = { val x: Int = A.r.m; x }; \"ok\""),
    one("named tuple label", "", "object A { type R = (a: Int, b: Int); def r: R = (1, 2) }", "object A { type R = (b: Int, a: Int); def r: R = (1, 2) }", "A.r.a.toString"),
    one("context function type", "", "object A { def f: String ?=> Int = 1 }", "object A { def f: Int ?=> Int = 1 }", "given String = \"\"; A.f.toString"),
    c("inferred type across three files", "", Map("a/A.scala" -> "object A { def f = 1 }", "a/B.scala" -> "object B { def g = A.f }", "a/C.scala" -> "object C { def h = B.g }", main -> "object Main { def out: String = C.h.toString }"), Set.empty, "a/A.scala" -> "object A { def f = 2L }"),

    // implicit scope and parents
    one("given added to the companion", "scala3 issue 13121", "class T; trait Low[X] { def s: String }; object Low { given any[X]: Low[X] with { def s = \"any\" } }; object T", "class T; trait Low[X] { def s: String }; object Low { given any[X]: Low[X] with { def s = \"any\" } }; object T { given t: Low[T] with { def s = \"t\" } }", "summon[Low[T]].s"),
    c("given added to the companion, other file", "", Map("a/L.scala" -> "trait Low[X] { def s: String }; object Low { given any[X]: Low[X] with { def s = \"any\" } }", "a/T.scala" -> "class T; object T", main -> "object Main { def out: String = summon[Low[T]].s }"), Set.empty, "a/T.scala" -> "class T; object T { given t: Low[T] with { def s = \"t\" } }"),
    c("companion with a given added", "", Map("a/L.scala" -> "trait Low[X] { def s: String }; object Low { given any[X]: Low[X] with { def s = \"any\" } }", "a/T.scala" -> "class T", main -> "object Main { def out: String = summon[Low[T]].s }"), Set.empty, "a/T.scala" -> "class T; object T { given t: Low[T] with { def s = \"t\" } }"),
    c("parent's constructor gains a using parameter", "scala3 issue 18309", Map("a/A.scala" -> "class A { def s = \"none\" }", "a/G.scala" -> "class G(val n: String); object G { given G(\"g\") }", "a/B.scala" -> "class B extends A", main -> "object Main { def out: String = new B().s }"), Set.empty, "a/A.scala" -> "class A(using g: G) { def s = g.n }"),
    c("java class in the default package", "zinc issue 1812", Map("a/J.java" -> "public interface J { int f(); }", "a/B.scala" -> "class B extends J { def f(): Int = 1 }", main -> "object Main { def out: String = new B().f().toString }"), Set.empty, "a/J.java" -> "public interface J { long f(); }"),
    c("java class in a package", "", Map("a/J.java" -> "package j; public interface J { int f(); }", "a/B.scala" -> "class B extends j.J { def f(): Int = 1 }", main -> "object Main { def out: String = new B().f().toString }"), Set.empty, "a/J.java" -> "package j; public interface J { long f(); }"),
    c("value class's underlying type", "", Map("a/V.scala" -> "class V(val x: Int) extends AnyVal", "a/T.scala" -> "trait T { def f(v: V): Any = v.x }", "a/K.scala" -> "class K extends T", main -> "object Main { def out: String = new K().f(new V(1)).toString }"), Set.empty, "a/V.scala" -> "class V(val x: Long) extends AnyVal"),
    one("annotation argument", "zinc PR 1842", "class ann(s: String) extends scala.annotation.StaticAnnotation; class A { @ann(\"a\") def f: Int = 1 }", "class ann(s: String) extends scala.annotation.StaticAnnotation; class A { @ann(\"b\") def f: Int = 1 }", "new A().f.toString"),
    c("initialiser added to a parent", "retronym/scala3 PR 47", Map("a/N.scala" -> "object N { var n = 0; inline def ignore(x: Any): Unit = () }", "a/A.scala" -> "class A", "a/B.scala" -> "class B extends A", main -> "object Main { def out: String = { N.ignore(new B); N.n.toString } }"), Set.empty, "a/A.scala" -> "class A { N.n += 1 }"),

    // over-compilation
    c("extension with its own type parameter, body edit", "scala3 issue 27305", Map("a/A.scala" -> "object A { extension [T](x: List[T]) def foo[U](f: T => U): List[U] = x.map(f) }", main -> "object Main { def out: String = { import A.*; List(1).foo(_ + 1).toString } }"), Set("a/A.scala"), "a/A.scala" -> "object A { extension [T](x: List[T]) def foo[U](f: T => U): List[U] = x.map(f).reverse }"),
    c("inline method calls inline method, unrelated edit", "scala3 PR 27839", Map("a/A.scala" -> "object A { inline def f(x: Int): Int = g(x) + 1; inline def g(x: Int): Int = x; def h: Int = 1 }", main -> "object Main { def out: String = A.f(1).toString }"), Set("a/A.scala"), "a/A.scala" -> "object A { inline def f(x: Int): Int = g(x) + 1; inline def g(x: Int): Int = x; def h: Int = 2 }"),
    c("projection through an abstract type, subclass edit", "scala3 issue 27189", Map("a/P.scala" -> "trait Db; trait Back { type Database <: Db; def mk: Database }; trait Prof { type Backend <: Back; val backend: Backend }\ntrait PgBack extends Back { class D extends Db; type Database = D; def mk = new D }; trait Pg extends Prof { type Backend = PgBack }", "a/S.scala" -> "class S { def db: Pg#Backend#Database = null.asInstanceOf[Pg#Backend#Database]; def z: Int = 1 }", main -> "object Main { def out: String = String.valueOf(new S().db) }"), Set("a/S.scala"), "a/S.scala" -> "class S { def db: Pg#Backend#Database = null.asInstanceOf[Pg#Backend#Database]; def z: Int = 2 - 1 }"),
    c("line added above an inline method", "", Map("a/A.scala" -> "object A { inline def f: Int = 1 }", main -> "object Main { def out: String = A.f.toString }"), Set("a/A.scala"), "a/A.scala" -> "\n\nobject A { inline def f: Int = 1 }"),
    c("line added above a macro", "", Map("a/M.scala" -> macroDef("Expr(\"1\")"), "b/Main.scala" -> macroUser), Set("a/M.scala"), "a/M.scala" -> ("\n\n" + macroDef("Expr(\"1\")")))
  ) ++ nodes

  /** The Scala 2.13 counterparts of the gaps above, to tell a regression from what the monorepo lives with today. */
  def scala2: List[Case] = {
    val h = "import scala.language.experimental.macros\nimport scala.reflect.macros.blackbox.Context\n"
    def mac(body: String) = h + s"object M { def m: String = macro impl; def impl(c: Context): c.Tree = { import c.universe._; val s = $body; q\"$$s\" } }"
    val fields = h + """object M { def fields[T]: String = macro impl[T]; def impl[T: c.WeakTypeTag](c: Context): c.Tree = { import c.universe._
      def show(t: Type, d: Int): String = t.decls.sorted.collect { case m: MethodSymbol if m.isCaseAccessor => m.name.toString + (if (d == 0) "" else "(" + show(m.returnType, d - 1) + ")") }.mkString(",")
      val s = show(weakTypeOf[T], 1); q"$s" } }"""
    List(
      c("macro implementation, other module", "", Map("a/M.scala" -> mac("\"1\""), "b/Main.scala" -> macroUser), Set.empty, "a/M.scala" -> mac("\"2\"")),
      c("macro helper, same module", "", Map("a/H.scala" -> "object H { def h: String = \"1\" }", "a/M.scala" -> mac("H.h"), "b/Main.scala" -> macroUser), Set.empty, "a/H.scala" -> "object H { def h: String = \"2\" }"),
      c("macro helper, own module", "", Map("a/H.scala" -> "object H { def h: String = \"1\" }", "b/M.scala" -> mac("H.h"), "c/Main.scala" -> macroUser), Set.empty, "a/H.scala" -> "object H { def h: String = \"2\" }"),
      c("macro reads fields of its type argument", "", Map("a/M.scala" -> fields, "b/P.scala" -> "case class P(x: Int)", "b/Main.scala" -> "object Main { def out: String = M.fields[P] }"), Set.empty, "b/P.scala" -> "case class P(x: Int, y: Int)"),
      c("macro reads fields of a field's type", "", Map("a/M.scala" -> fields, "b/Q.scala" -> "case class Q(a: Int)", "b/P.scala" -> "case class P(x: Q)", "b/Main.scala" -> "object Main { def out: String = M.fields[P] }"), Set.empty, "b/Q.scala" -> "case class Q(a: Int, b: Int)"),
      one("type of a refinement's member", "", "object A { def r: { def m: Int } = new { def m = 1 } }", "object A { def r: { def m: String } = new { def m = \"s\" } }", "val x = A.r.m; x.toString"),
      one("extractor's result class changes", "", "case class P(a: Int, b: Int)\nobject E { def unapply(x: Int): Option[P] = Some(P(x, x)) }", "case class P(a: Long, b: Int)\nobject E { def unapply(x: Int): Option[P] = Some(P(x, x)) }", "1 match { case E(p) => p.toString }"),
      Case("sealed child added, match on a field", "", edit(Map("a/S.scala" -> "sealed trait S; case class SA(v: Int) extends S; case class SB(v: Int) extends S; object All { def all: List[S] = List(SB(1)) }", "a/W.scala" -> "case class W(v: S); object Wrap { def wrapped: W = W(All.all.last) }", main -> "object Main { def out: String = Wrap.wrapped match { case W(_: SA) => \"a\"; case W(_: SB) => \"b\" } }"), "a/S.scala" -> "sealed trait S; case class SA(v: Int) extends S; case class SB(v: Int) extends S; case class SC(v: Int) extends S; object All { def all: List[S] = List(SB(1), SC(1)) }"), opts = List("-Werror")),
      c("value class's underlying type", "", Map("a/V.scala" -> "class V(val x: Int) extends AnyVal", "a/T.scala" -> "trait T { def f(v: V): Any = v.x }", "a/K.scala" -> "class K extends T", main -> "object Main { def out: String = new K().f(new V(1)).toString }"), Set.empty, "a/V.scala" -> "class V(val x: Long) extends AnyVal"),
      c("initialiser added to a parent", "", Map("a/N.scala" -> "object N { var n = 0; @inline def ignore(x: Any): Unit = () }", "a/A.scala" -> "class A", "a/B.scala" -> "class B extends A", main -> "object Main { def out: String = { N.ignore(new B); N.n.toString } }"), Set.empty, "a/A.scala" -> "class A { N.n += 1 }"),
      c("java constant read by a constant", "", Map("a/J.java" -> "public class J { public static final int K = 1; }", "a/L.scala" -> "object L { final val k = J.K }", main -> "object Main { def out: String = L.k.toString }"), Set.empty, "a/J.java" -> "public class J { public static final int K = 2; }")
    )
  }

  /** The entity plugin of ../plugin. */
  private def nodes: List[Case] = {
    val h = "import opt.*\nimport opt.Api.*\n"
    def n(name: String, before: String, after: String, client: String, minimal: Set[String] = Set.empty) =
      c("node: " + name, "", Map("a/A.scala" -> (h + before), main -> s"${h}object Main { def out: String = { $client } }"), minimal, "a/A.scala" -> (h + after)).copy(plugin = true)
    List(
      n("body", "@entityA class E { @nodeA def f(i: Int): Int = i }", "@entityA class E { @nodeA def f(i: Int): Int = i + 1 }", "asNode(new E().f(1)).toString", Set("a/A.scala")),
      n("result type", "@entityA class E { @nodeA def f(i: Int): Int = i }", "@entityA class E { @nodeA def f(i: Int): Long = i }", "asNode(new E().f(1)).toString", Set("a/A.scala", main)),
      n("@nodeA added", "@entityA class E { def f(i: Int): Int = i }", "@entityA class E { @nodeA def f(i: Int): Int = i }", "new E().f(1).toString"),
      n("@nodeA removed", "@entityA class E { @nodeA def f(i: Int): Int = i }", "@entityA class E { def f(i: Int): Int = i }", "asNode(new E().f(1)).toString"),
      n("@nodeA removed, other member used", "@entityA class E { @nodeA def f(i: Int): Int = i; def g: Int = 1 }", "@entityA class E { def f(i: Int): Int = i; def g: Int = 1 }", "new E().g.toString", Set("a/A.scala")),
      n("private node becomes a plain method, inline caller", "@entityA class E { @nodeA private def p(i: Int): Int = i; inline def q(i: Int): Node[Int] = asNode(this.p(i)) }", "@entityA class E { private def p(i: Int): Int = i; inline def q(i: Int): Node[Int] = asNode(this.p(i)) }", "new E().q(1).toString"),
      n("private node's result type, inline caller", "@entityA class E { @nodeA private def p(i: Int): Int = i; inline def q(i: Int): String = asNode(this.p(i)).toString }", "@entityA class E { @nodeA private def p(i: Int): Long = i; inline def q(i: Int): String = asNode(this.p(i)).toString }", "new E().q(1)"),
      c("node: parent's method becomes a node, override in another file", "", Map("a/A.scala" -> (h + "@entityA abstract class E { def f(i: Int): Int = i }"), "a/B.scala" -> (h + "@entityA class S extends E { override def f(i: Int): Int = super.f(i) + 1 }"), main -> (h + "object Main { def out: String = new S().f(1).toString }")), Set.empty, "a/A.scala" -> (h + "@entityA abstract class E { @nodeA def f(i: Int): Int = i }")).copy(plugin = true),
      n("constructor parameter added", "@entityA class E(val x: Int) { @nodeA def f: Int = x }", "@entityA class E(val x: Int, val y: Int = 5) { @nodeA def f: Int = x + y }", "asNode(E(1).f).toString"),
      n("node added, companion's property used", "@entityA class E(val x: Int) { @nodeA def f: Int = x }", "@entityA class E(val x: Int) { @nodeA def f: Long = x }", "E.f.f(E(1)).toString"),
      n("@entityA removed", "@entityA class E(val x: Int)", "class E(val x: Int)", "E(1).isInstanceOf[Entity].toString")
    )
  }

  /** Scripted tests of sbt/zinc: a directory per project, `changes`, and a script that copies files and builds. */
  def scripted(root: Path): List[Case] = {
    // a test that swaps a jar needs a second compiler
    def usesJar(p: Path) = Files.readString(p).contains(".jar")
    val s = Files.walk(root); val scripts = try s.iterator.asScala.filter(p => Set("pending", "test")(p.getFileName.toString) && !usesJar(p)).toList.sortBy(_.toString).distinctBy(_.getParent) finally s.close()
    scripts.map { f =>
      val d = f.getParent; val json = Files.readString(d.resolve("build.json"))
      // the harness builds modules in name order
      val order = if (json.contains("dependsOn")) Map("lib" -> "a_lib", "app" -> "b_app") else Map("p" -> "p")
      def mod(p: String) = order.get(p.takeWhile(_ != '/')).map(_ + p.dropWhile(_ != '/'))
      val w = Files.walk(d); val all = try w.iterator.asScala.filter(p => (p.toString.endsWith(".scala") || p.toString.endsWith(".java")) && !d.relativize(p).toString.contains("changes/")).toList finally w.close()
      var files = all.flatMap(p => mod(d.relativize(p).toString).map(_ -> Files.readString(p))).toMap
      val steps = List.newBuilder[Step]
      Files.readAllLines(f).asScala.map(_.trim.split("\\s+").toList).foreach {
        case "$" :: "copy-file" :: from :: to :: _ if mod(to).isDefined && Files.exists(d.resolve(from)) => files += mod(to).get -> Files.readString(d.resolve(from))
        case "$" :: "delete" :: xs => files --= xs.flatMap(mod)
        case (">" | "->") :: cmd :: args if cmd.endsWith("/run") || cmd.endsWith("/compile") => steps += Step(files, args)
        case _ => ()
      }
      Case(d.getFileName.toString, "", steps.result())
    }
  }
}
