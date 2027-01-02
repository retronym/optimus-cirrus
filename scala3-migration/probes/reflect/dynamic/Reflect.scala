import scala.reflect.runtime.universe._
// The same call sites' operations through scala-reflect 2.13, starting from a Class.
object ReflectOps {
  def show(k: String)(v: => Any): Unit = println(k + " = " + (try String.valueOf(v) catch { case e: Throwable => "FAILS " + e.getClass.getSimpleName + ": " + String.valueOf(e.getMessage).linesIterator.next().take(110) }))
  def main(a: Array[String]): Unit = {
    lazy val m = runtimeMirror(getClass.getClassLoader)
    def cls(n: String) = m.classSymbol(Class.forName(n))
    show("isCaseClass Leaf")(cls("d.Leaf").isCaseClass)
    show("field types Opts")(cls("d.Opts").primaryConstructor.typeSignature.paramLists.head.map(s => s"${s.name}: ${s.typeSignature}").mkString(", "))
    show("primary constructor TwoCtors")(cls("d.TwoCtors").primaryConstructor.typeSignature)
    show("companion TwoCtors")(cls("d.TwoCtors").companion)
    show("module of Day.Mon class (JacksonSingletonSupport)")(cls("d.Day$Mon$").isModuleClass)
    show("companion of Day (EnumDeserializer)")(m.reflectModule(cls("d.Day").companion.asModule).instance.getClass)
    show("values of Day (Enum.values)")(cls("d.Day").toType.companion.decls.collect { case d: ModuleSymbol => d.name }.mkString(","))
    show("sealed children of Day (ClassInfo)")(cls("d.Day").knownDirectSubclasses.map(_.name).mkString(","))
    show("scala annotation on Marked.a (key/indexed lookup)")(cls("d.Marked").toType.decl(TermName("a")).annotations.map(_.tree.tpe).mkString(","))
    show("type of HasEnum.c")(cls("d.HasEnum").toType.decl(TermName("c")).typeSignature)
    show("inner module by name")(m.staticModule("d.InnerImpl.E"))
  }
}
