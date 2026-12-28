// Compile-only stand-ins for optimus.platform.runtime-compiler, which the public export lacks.
package optimus.platform {
  object PackageAliases { def aliasFlags: Seq[String] = Nil }
}
package optimus.platform.util {
  class RuntimeScalaCompiler(pluginJars: String, plugins: Seq[String]) { def compile(source: String): Class[_] = ??? }
  object RuntimeScalaCompiler { def classPathSeq: Seq[String] = Nil; def classpath: String = "" }
}
