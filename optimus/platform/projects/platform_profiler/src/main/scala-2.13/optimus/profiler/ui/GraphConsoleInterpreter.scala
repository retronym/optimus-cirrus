/*
 * Morgan Stanley makes this available to you under the Apache License, Version 2.0 (the "License").
 * You may obtain a copy of the License at http://www.apache.org/licenses/LICENSE-2.0.
 * See the NOTICE file distributed with this work for additional information regarding copyright ownership.
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */
package optimus.profiler.ui

import optimus.platform._
import optimus.platform.utils.ClassPathUtils
import optimus.profiler.DebuggerUI
import optimus.scalacompat.repl.ScalaInterpreter
import optimus.scalacompat.repl.ScalaInterpreterSettings

import java.io.PrintWriter
import java.io.Writer
import scala.reflect.runtime.{universe => ru}
import scala.tools.nsc.Settings

/** What the console needs from the compiler of the running Scala version. */
private[ui] trait GraphConsoleInterpreter {
  private[ui] def createInterpreter(buffer: Writer, executeFirst: String) = {
    ScalaInterpreter(new ScalaInterpreterSettings {
      override def classpath: String = ClassPathUtils.expandedApplicationClasspathString
      override def useJavaClasspath = true
      override def out = new PrintWriter(buffer)
      override def parentClassLoader: Option[ClassLoader] = Some(DebuggerUI.getClass.getClassLoader)
      override def seedScript: String = executeFirst
      override def changeLineName = true
      override def maxPrintString: Option[Int] = Some(1000)
      override def echoInit = false
      override def scalaSettings(settings: Settings): Unit = {
        super.scalaSettings(settings)
        settings.YaliasPackage.tryToSet(PackageAliases.aliases)
      }
    })
  }

  private val StartExcludes = "^(Abstract|StrictOptimized|Has).*".r
  private val EndExcludes = ".*(Ops|Like|Template|Optimized|Defaults|Parallelizable|Serializable)$" r
  def getType[T](jclasz: Class[T]): String = {
    val iu = ru.asInstanceOf[reflect.runtime.JavaUniverse]; import iu._
    def isUnprincipledBaseClass(sym: ClassSymbol): Boolean = {
      val name = sym.name.toString
      name == "Serializable" ||
      sym.enclosingPackage.fullNameString.startsWith("scala.collection") && {
        StartExcludes.pattern.matcher(name).matches || EndExcludes.pattern.matcher(name).matches
      }
    }
    try {
      if (jclasz.isHidden)
        return getType(jclasz.getSuperclass)
      // the hope is to produce a string which can be compiled by REPL into a useful type for a value with class `jclasz`.
      val clasz = iu runtimeMirror jclasz.getClassLoader classSymbol jclasz
      val tpe = clasz.baseClasses.collectFirst {
        case base: ClassSymbol
            if ( // find the first base class instance which
              base.owner.hasPackageFlag // - is owned by a package (so no Foo$Bar names)
                && !base.isModuleClass // - isn't itself a module (so no scala.None$)
                && !(base.isPrivate || base.isProtected) // - is likely to be visible to us
                && !isUnprincipledBaseClass(base) // - isn't unuseful for various reasons
            ) => //
          clasz.tpe.erasure baseType base // and resolve it as the actual base type
        // (this means that nodes are typed as PropertyNode[Whatever], for instance)
      }.get
      def loop(tpe: Type): String = tpe match {
        case TypeRef(_, sym, args) =>
          sym.fullNameString + (if (args.isEmpty) "" else args.map(loop).mkString("[", ",", "]"))
        case SingleType(_, sym) => sym.fullNameString
        case ExistentialType(quants, ul) =>
          loop(ul.map {
            case q if quants contains q.typeSymbol => q.typeSymbol.info.upperBound
            case t                                 => t
          })
      }
      loop(tpe)
    } catch {
      case _: Throwable => jclasz.getName
    }
  }
}
