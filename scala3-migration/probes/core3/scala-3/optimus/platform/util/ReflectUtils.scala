package optimus.platform.util

import optimus.core.utils.RuntimeMirror
import optimus.platform.annotations.parallelizable
import optimus.reflect.universe
import optimus.reflect.universe._

@parallelizable
object ReflectUtils {
  def mkTypeTag[T](tpe: Type, mirror: universe.Mirror): TypeTag[T] = TypeTag.fromType[T](tpe, mirror)

  def typeTagForClass[T](cls: Class[T]): TypeTag[T] = {
    val mirror = RuntimeMirror.forClass(cls)
    mkTypeTag[T](mirror.classSymbol(cls).info, mirror)
  }

  def extractRealTypesAndStructuralMethods(u: universe.type)(tpe: Type): (List[Type], List[MethodSymbol]) = {
    def all(ps: List[Type], ms: List[MethodSymbol]) = {
      val (parentTypes, parentMethods) = ps.map(p => extractRealTypesAndStructuralMethods(u)(p)).unzip
      (parentTypes.flatten, ms ::: parentMethods.flatten)
    }
    tpe.dealias match {
      case RefinedType(parents, scope) => all(parents, scope.toList.collect { case m: MethodSymbol => m })
      case TypeBounds(_, hi)           => extractRealTypesAndStructuralMethods(u)(hi)
      case other =>
        tpe.typeSymbol.typeSignature match {
          case TypeBounds(_, hi) => extractRealTypesAndStructuralMethods(u)(hi)
          case ClassInfoType(parents, decls, sym) if sym.name.toString.contains("anon") =>
            all(parents, decls.toList.collect { case m if m.isMethod && !m.isConstructor => m.asMethod })
          case _ => (List(other), Nil)
        }
    }
  }

  def getValues[T: WeakTypeTag]: Set[T] = {
    val mirror = RuntimeMirror.forClass(this.getClass)
    val tpe = weakTypeOf[T]
    tpe.companion.members.collect {
      case sym if sym.isModule && sym.typeSignature <:< tpe => mirror.reflectModule(sym.asModule).instance.asInstanceOf[T]
    }.toSet
  }

  def knownDirectSubclasses[T: WeakTypeTag]: Set[Symbol] = weakTypeOf[T].typeSymbol.asClass.knownDirectSubclasses

  def getCompanion[T](klass: Class[_]): T = {
    val moduleClass: Class[_] = Class.forName(klass.getName + "$", true, klass.getClassLoader)
    moduleClass.getField("MODULE$").get(moduleClass).asInstanceOf[T]
  }

  private class ScalaReflectLock
  val scalaReflectLock: Object = new ScalaReflectLock
}
