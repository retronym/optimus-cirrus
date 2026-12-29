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
package optimus.platform.pickling

import java.util.concurrent.ConcurrentHashMap

import optimus.core.utils.RuntimeMirror
import optimus.reflect.universe._

import scala.annotation.implicitNotFound
import scala.language.implicitConversions

/**
 * What storage needs to know about a type: which pickler it gets, the manifest its unpickler asks for, and the field
 * type it is registered as. It needs no reflection, so that a macro can write one down where code names a type: see
 * [[TypeDescOf]]. [[TypeDesc.of]] makes one from a reflection type.
 *
 * @param cls  the class that values have at run time
 * @param name the full Scala name of the class, which is stored. It can't be worked out from `cls`: `Holder.Leaf` has
 *             the class `Holder$Leaf$`
 */
final case class TypeDesc(
    cls: Class[_],
    name: String,
    args: List[TypeDesc] = Nil,
    form: TypeDesc.Form = TypeDesc.Plain) {
  import TypeDesc._

  // The type that this was made from, if any
  @transient private[pickling] var source: Type = _

  /**
   * The type, for code that can't work with a descriptor yet. This starts reflection. It has no aliases. If a macro
   * wrote the descriptor, unknown type arguments are replaced by their upper bounds.
   */
  def tpe: Type = if (source ne null) PicklingReflectionUtils.tpeDeepDealias(source) else reflection.toType(this)

  // Every pickler lookup hashes the whole tree
  override lazy val hashCode: Int = (cls, name, args, form).##

  /**
   * The name that rules for exactly this type are registered under. All Scala enumerations share one class, so theirs is
   * the name of the object.
   */
  def key: String = form match {
    case Parameter(_, bounds) => bounds.key
    case EnumValue(owner) => owner.name
    case Intersection(parents) =>
      parents.find(_.form.isInstanceOf[EnumValue]).fold(parents.map(_.key).mkString(" with "))(_.key)
    case _ => name
  }

  /** The last part of the name, which is what an embeddable is stored under. */
  def simpleName: String = name.substring(name.lastIndexOf('.') + 1)

  /** The classes that a value is certain to conform to. */
  def bounds: List[Class[_]] = form match {
    case Intersection(parents) => parents.flatMap(_.bounds)
    case Wildcard(_, high)     => high.bounds
    case Parameter(_, bounds)  => bounds.bounds
    case _                     => cls :: Nil
  }

  def conformsTo(superclass: Class[_]): Boolean = bounds.exists(superclass.isAssignableFrom)

  /** The class and everything it extends, in linearization order, which decides between two rules that both match. */
  def superclasses: List[Class[_]] =
    bounds.foldLeft(List.empty[Class[_]])((acc, c) => linearize(c).filterNot(acc.contains) ::: acc)

  def manifest: Manifest[_] = form match {
    case _ if name == NothingName => Manifest.Nothing
    case _ if name == AnyName     => Manifest.Any
    case Intersection(parents)    => Manifest.intersectionType(parents.map(_.manifest): _*)
    case Wildcard(low, high)      => Manifest.wildcardType(low.manifest, high.manifest)
    case Parameter(_, bounds)     => bounds.manifest
    case EnumValue(owner)         => owner.manifest
    case Existential              => Manifest.classType(cls)
    case Plain | ValueClass(_) =>
      args.map(_.manifest) match {
        case Nil          => Manifest.classType(cls)
        case head :: tail => Manifest.classType(cls, head, tail: _*)
      }
  }

  /**
   * This type as seen from an instance of a generic class, whose own type parameters it may mention. Without arguments,
   * each parameter is replaced by its bounds, which is what [[TypeDesc.of]] makes of one.
   */
  def instantiate(typeArgs: List[TypeDesc]): TypeDesc = {
    def in(desc: TypeDesc) = desc.instantiate(typeArgs)
    form match {
      case Parameter(index, bounds)          => typeArgs.lift(index).getOrElse(in(bounds))
      case Wildcard(low, high)               => wildcard(in(low), in(high))
      case Intersection(parents)             => copy(form = Intersection(parents.map(in)))
      case _ if cls.isArray && args.nonEmpty => array(in(args.head))
      case _                                 => copy(args = args.map(in))
    }
  }

  override def toString: String = form match {
    case Intersection(parents) => parents.mkString(" with ")
    case EnumValue(owner)      => s"$owner.Value"
    case Wildcard(_, high)     => s"_ <: $high"
    case Parameter(index, _)   => s"#$index"
    case _                     => if (args.isEmpty) name else args.mkString(s"$name[", ",", "]")
  }
}

object TypeDesc {
  sealed trait Form
  case object Plain extends Form

  /** `Option[_]`: the arguments are known only by their bounds. */
  case object Existential extends Form

  /** `A with B`. The class and name are those of the erasure. */
  final case class Intersection(parents: List[TypeDesc]) extends Form

  /** An unknown type argument, or a type parameter outside of a [[ClassDesc]]. The class is that of the upper bound. */
  final case class Wildcard(low: TypeDesc, high: TypeDesc) extends Form

  /** A type parameter of the class whose [[ClassDesc]] this belongs to. `bounds` is a [[Wildcard]]. */
  final case class Parameter(index: Int, bounds: TypeDesc) extends Form

  /** A value of the Scala enumeration `owner`. */
  final case class EnumValue(owner: TypeDesc) extends Form

  /** A class that extends `AnyVal`. Field types are registered under the name of what it wraps, such as `scala.Int`. */
  final case class ValueClass(erasedName: String) extends Form

  private[pickling] val NothingName = "scala.Nothing"
  private[pickling] val NullName = "scala.Null"
  private[pickling] val AnyName = "scala.Any"
  private[pickling] val AnyValName = "scala.AnyVal"

  // The names of these two classes can't be written in Scala
  val Nothing: TypeDesc = TypeDesc(Class.forName("scala.runtime.Nothing$"), NothingName)
  val Null: TypeDesc = TypeDesc(Class.forName("scala.runtime.Null$"), NullName)

  /** The class of an array depends on the element, which may be known only from another descriptor. */
  def array(element: TypeDesc): TypeDesc =
    TypeDesc(java.lang.reflect.Array.newInstance(element.cls, 0).getClass, "scala.Array", element :: Nil)

  /** An unknown type argument. Its own name means nothing outside the type. */
  def wildcard(low: TypeDesc, high: TypeDesc): TypeDesc = TypeDesc(high.cls, "_", Nil, Wildcard(low, high))

  private[pickling] def parameter(index: Int, bounds: TypeDesc): TypeDesc =
    TypeDesc(bounds.cls, "_", Nil, Parameter(index, bounds))

  /** The types that have no class of the same name. */
  private[pickling] def named(name: String): Option[TypeDesc] = name match {
    case NothingName          => Some(Nothing)
    case NullName             => Some(Null)
    case AnyName | AnyValName => Some(TypeDesc(classOf[Object], name))
    case _                    => primitives.get(name).map(TypeDesc(_, name))
  }

  private lazy val primitives: Map[String, Class[_]] = Map(
    "scala.Boolean" -> classOf[Boolean],
    "scala.Byte" -> classOf[Byte],
    "scala.Char" -> classOf[Char],
    "scala.Double" -> classOf[Double],
    "scala.Float" -> classOf[Float],
    "scala.Int" -> classOf[Int],
    "scala.Long" -> classOf[Long],
    "scala.Short" -> classOf[Short],
    "scala.Unit" -> classOf[Unit]
  )

  /** Describes a type that is known only to reflection. */
  def of(tpe: Type): TypeDesc = reflection.of(tpe)

  /** Describes a class. Its type parameters, if any, are unknown arguments. Reflection is used if it has no record. */
  def ofClass(cls: Class[_]): TypeDesc = ClassDesc.of(cls) match {
    case Some(desc) => desc.tpe.instantiate(Nil)
    case None if cls.isPrimitive => primitives.collectFirst { case (name, `cls`) => TypeDesc(cls, name) }.get
    case None if isPlainJava(cls) => TypeDesc(cls, cls.getName)
    case None => of(PicklingReflectionUtils.classToType(cls))
  }

  // These have the same name in Scala
  private def isPlainJava(cls: Class[_]): Boolean =
    (cls.getClassLoader eq null) && !cls.isArray && (cls.getEnclosingClass eq null) && cls.getTypeParameters.isEmpty

  private def linearize(c: Class[_]): List[Class[_]] = {
    val parents = Option(c.getSuperclass).toList ::: c.getInterfaces.toList
    c :: parents.foldLeft(List.empty[Class[_]])((acc, p) => linearize(p).filterNot(acc.contains) ::: acc)
  }
}

/** Separate, so that a descriptor written by a macro can be used without starting reflection. */
private object reflection {
  import TypeDesc._

  private val mirror = RuntimeMirror.forClass(getClass)
  private val enumeration = typeOf[Enumeration]
  private val enumValue = typeOf[Enumeration#Value]
  private val cache = new ConcurrentHashMap[Type, TypeDesc]

  def of(tpe: Type): TypeDesc = {
    val known = cache.get(tpe)
    if (known ne null) known
    else {
      val desc = describe(tpe, Nil)
      cache.putIfAbsent(tpe, desc)
      desc
    }
  }

  // `within` holds the type parameters whose bounds are being described, as in `T <: Comparable[T]`
  private def describe(tpe: Type, within: List[Symbol]): TypeDesc = {
    val desc = describeOnly(tpe, within)
    if ((desc eq Nothing) || (desc eq Null)) desc
    else {
      desc.source = tpe
      desc
    }
  }

  private def describeOnly(tpe: Type, within: List[Symbol]): TypeDesc = tpe.dealias match {
    case t @ RefinedType(parents, _) =>
      val erased = t.erasure
      val form = Intersection(parents.map(describe(_, within)))
      TypeDesc(mirror.runtimeClass(erased), erased.typeSymbol.fullName, Nil, form)
    case ExistentialType(_, underlying) =>
      val desc = describe(underlying, within)
      if (desc.form == Plain) desc.copy(form = Existential) else desc
    case t =>
      val symbol = t.typeSymbol
      symbol.info match {
        case TypeBounds(_, high) if within.contains(symbol) =>
          TypeDesc(mirror.runtimeClass(high.erasure), "_")
        case TypeBounds(low, high) =>
          wildcard(describe(low, symbol :: within), describe(high, symbol :: within))
        case _ =>
          symbol.fullName match {
            case NothingName => Nothing
            case NullName    => Null
            // These have no class of their own
            case name @ (AnyName | AnyValName) => TypeDesc(classOf[Object], name)
            case name => TypeDesc(mirror.runtimeClass(t), name, t.typeArgs.map(describe(_, within)), formOf(t))
          }
      }
  }

  private def formOf(tpe: Type): Form = tpe match {
    case TypeRef(prefix, _, _) if tpe <:< enumValue && prefix <:< enumeration =>
      val owner = PicklingReflectionUtils.getUnderlyingType(prefix)
      EnumValue(TypeDesc(mirror.runtimeClass(owner), owner.typeSymbol.fullName))
    case _ if tpe.typeSymbol.isClass && tpe.typeSymbol.asClass.isDerivedValueClass =>
      ValueClass(tpe.erasure.typeSymbol.fullName)
    case _ => Plain
  }

  def toType(desc: TypeDesc): Type = desc.form match {
    case Intersection(parents) => internal.refinedType(parents.map(_.tpe), NoSymbol)
    case Wildcard(_, high)     => high.tpe
    case Parameter(_, bounds)  => bounds.tpe
    case EnumValue(owner) if desc.cls == classOf[Enumeration#Value] =>
      internal.typeRef(owner.tpe, enumValue.typeSymbol, Nil)
    case _ =>
      val args = desc.args.map(_.tpe)
      desc.name match {
        case NothingName                  => definitions.NothingTpe
        case NullName                     => definitions.NullTpe
        case AnyName                      => definitions.AnyTpe
        case AnyValName                   => definitions.AnyValTpe
        case _ if desc.cls.isArray        => appliedType(definitions.ArrayClass.toType, args)
        case name if desc.cls.isPrimitive => mirror.staticClass(name).toType
        case _                            => member(mirror.classSymbol(desc.cls), args)
      }
  }

  // The type of a class or object as it is seen from outside
  private def member(symbol: ClassSymbol, args: List[Type]): Type = {
    val owner = symbol.owner
    if (symbol.isModuleClass) {
      val isStatic = owner.isPackageClass || owner.isStatic
      internal.singleType(if (isStatic) internal.thisType(owner) else member(owner.asClass, Nil), symbol.module)
    } else if (owner.isClass && !owner.isPackageClass) internal.typeRef(member(owner.asClass, Nil), symbol, args)
    else if (args.isEmpty) symbol.toType
    else appliedType(symbol.toType, args)
  }
}

/**
 * The descriptor of `T`, written by a macro where `T` is known. For a type parameter, there has to be a `TypeDescOf` or
 * a `TypeTag` in scope.
 */
@implicitNotFound("No TypeDesc available for ${T}")
final class TypeDescOf[T](val desc: TypeDesc)

object TypeDescOf extends TypeDescOfMacros {
  def apply[T](implicit of: TypeDescOf[T]): TypeDesc = of.desc

  /** For code that passes a tag where a descriptor is expected. */
  implicit def fromTypeTag[T](tag: TypeTag[T]): TypeDescOf[T] = new TypeDescOf[T](TypeDesc.of(tag.tpe))
}
