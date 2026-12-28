package optimus.platform.relational.tree

import java.lang.reflect.{Type => JavaReflectType}

// Runtime half, trimmed from the real TypeInfo.scala; same constructor fields and normalisation.
class Signature(val name: String, val desc: String, val richReturnType: JavaReflectType) {
  def getName = name
  def returnType: String =
    java.lang.invoke.MethodType.fromMethodDescriptorString(desc, getClass.getClassLoader).returnType.getTypeName
  override def toString: String = s"$name$desc"
  override def hashCode: Int = name.## ^ desc.##
  override def equals(o: Any): Boolean = o match {
    case s: Signature => s.name == name && s.desc == desc
    case _            => false
  }
}
object Signature {
  def apply(name: String, ret: Class[_], args: Seq[Class[_]], rich: JavaReflectType): Signature =
    new Signature(name, java.lang.invoke.MethodType.methodType(ret, args.toArray[Class[_]]).toMethodDescriptorString, rich)
}
final case class TypeInfoParameterizedType(typeArgs: Seq[JavaReflectType], getRawType: JavaReflectType)
    extends java.lang.reflect.ParameterizedType {
  def getActualTypeArguments: Array[JavaReflectType] = typeArgs.toArray
  def getOwnerType: JavaReflectType = null
  override def toString = "" + getRawType + (if (typeArgs.isEmpty) "" else typeArgs.mkString("[", ", ", "]"))
}
final case class TypeInfoRefinedType(parentTypes: List[JavaReflectType]) extends JavaReflectType

case class TypeInfo[T](
    classes: Seq[Class[_]],
    pureStructuralMethods: Seq[Signature],
    primaryConstructorParams: Seq[(String, Class[_])],
    typeParams: Seq[TypeInfo[_]]) {
  def cast[U]: TypeInfo[U] = asInstanceOf[TypeInfo[U]]
  def concreteClass = classes.find(!_.isInterface)
  def interfaces = classes.filter(_.isInterface)
  lazy val name: String = (classes.map(_.getName) match {
    case head +: rest =>
      ((if (typeParams.isEmpty) head else typeParams.map(_.name).mkString(head + "[", ", ", "]")) +: rest).mkString(" with ")
    case _ => "AnyRef"
  }) + (if (pureStructuralMethods.isEmpty) "" else pureStructuralMethods.map(s => "def " + s.getName + ":" + s.returnType).mkString(" { ", "; ", " }"))
  def dump: String =
    s"$name | sigs=${pureStructuralMethods.map(s => s"$s:${s.richReturnType}").mkString(",")}" +
      s" | ctor=${primaryConstructorParams.map { case (n, c) => s"$n:${c.getName}" }.mkString(",")}" +
      s" | targs=${typeParams.map(t => "<" + t.dump + ">").mkString(",")}"
}

object TypeInfo extends TypeInfoMaterializer {
  private def prim[T](c: Class[_]) = new TypeInfo[T](Seq(c), Nil, Nil, Nil)
  implicit val BOOLEAN: TypeInfo[Boolean] = prim(classOf[Boolean])
  implicit val NOTHING: TypeInfo[Nothing] = prim(classOf[Nothing])
  implicit val INT: TypeInfo[Int] = prim(classOf[Int])
  implicit val STRING: TypeInfo[String] = prim(classOf[String])
  implicit val DOUBLE: TypeInfo[Double] = prim(classOf[Double])
  implicit val LONG: TypeInfo[Long] = prim(classOf[Long])
  implicit val ANY: TypeInfo[Any] = prim(classOf[Any])
  implicit val UNIT: TypeInfo[Unit] = prim(classOf[scala.runtime.BoxedUnit])

  def noInfo[T]: TypeInfo[T] = new TypeInfo[T](Nil, Nil, Nil, Nil)
  def javaTypeInfo[T](cls: Class[T]): TypeInfo[T] = new TypeInfo[T](Seq(cls), Nil, Nil, Nil)
  def findAllSupertypes(cls: Class[_]): Set[Class[_]] = {
    val immediate = Option[Class[_]](cls.getSuperclass).toSet ++ cls.getInterfaces
    immediate ++ immediate.flatMap(findAllSupertypes)
  }
  def createNormalized[T](cs: Seq[Class[_]], ms: Seq[Signature], ps: Seq[(String, Class[_])], ts: Seq[TypeInfo[_]]): TypeInfo[T] = {
    val (is, concretes) = cs.partition(_.isInterface)
    val sorted = concretes.distinct.sortBy(_.getName) ++ is.distinct.sortBy(_.getName)
    val sup = sorted.flatMap(findAllSupertypes).toSet
    new TypeInfo[T](sorted.filterNot(sup), ms.sortBy(_.getName), ps, ts)
  }
  def createTypeInfo[T](cs: Seq[Class[_]], ps: Seq[(String, Class[_])], ts: Seq[TypeInfo[_]]): TypeInfo[T] =
    createNormalized[T](cs, Nil, ps, ts)
  def intersect[A, B](a: TypeInfo[A], b: TypeInfo[B]): TypeInfo[A with B] =
    createNormalized[A with B](
      a.concreteClass.orElse(b.concreteClass).toSeq ++ Set[TypeInfo[_]](a, b).flatMap(_.interfaces).toSeq,
      Set[TypeInfo[_]](a, b).flatMap(_.pureStructuralMethods).toSeq,
      a.concreteClass.map(_ => a.primaryConstructorParams).getOrElse(b.primaryConstructorParams),
      List(a, b).flatMap(_.typeParams))
}
