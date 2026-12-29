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

/**
 * What storage needs to know about a type: which pickler it gets, the manifest its unpickler asks for, and the field
 * type it is registered as. Holds no reflection objects, so that a compiler can write one down as a constant.
 *
 * @param cls  the class that values have at run time
 * @param name the full Scala name of the class, which is stored. It can't be worked out from `cls`: `Holder.Leaf` has
 *             the class `Holder$Leaf$`
 */
private[optimus] final case class TypeDesc(
    cls: Class[_],
    name: String,
    args: List[TypeDesc] = Nil,
    form: TypeDesc.Form = TypeDesc.Plain) {
  import TypeDesc._

  // Every pickler lookup hashes the whole tree
  override lazy val hashCode: Int = (cls, name, args, form).##

  /**
   * The name that rules for exactly this type are registered under. All Scala enumerations share one class, so theirs is
   * the name of the object.
   */
  def key: String = form match {
    case EnumValue(owner) => owner.name
    case Intersection(parents) =>
      parents.find(_.form.isInstanceOf[EnumValue]).fold(parents.map(_.key).mkString(" with "))(_.key)
    case _ => name
  }

  /** The classes that a value is certain to conform to. */
  def bounds: List[Class[_]] = form match {
    case Intersection(parents) => parents.flatMap(_.bounds)
    case Wildcard(_, high)     => high.bounds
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
    case EnumValue(owner)         => owner.manifest
    case Existential              => Manifest.classType(cls)
    case Plain | ValueClass(_) =>
      args.map(_.manifest) match {
        case Nil          => Manifest.classType(cls)
        case head :: tail => Manifest.classType(cls, head, tail: _*)
      }
  }
}

private[optimus] object TypeDesc {
  sealed trait Form
  case object Plain extends Form

  /** `Option[_]`: the arguments are known only by their bounds. */
  case object Existential extends Form

  /** `A with B`. The class and name are those of the erasure. */
  final case class Intersection(parents: List[TypeDesc]) extends Form

  /** An unknown type argument, or a type parameter. The class is that of the upper bound. */
  final case class Wildcard(low: TypeDesc, high: TypeDesc) extends Form

  /** A value of the Scala enumeration `owner`. */
  final case class EnumValue(owner: TypeDesc) extends Form

  /** A class that extends `AnyVal`. Field types are registered under the name of what it wraps, such as `scala.Int`. */
  final case class ValueClass(erasedName: String) extends Form

  private[pickling] val NothingName = "scala.Nothing"
  private[pickling] val NullName = "scala.Null"
  private[pickling] val AnyName = "scala.Any"

  private val mirror = RuntimeMirror.forClass(getClass)
  private val enumeration = typeOf[Enumeration]
  private val enumValue = typeOf[Enumeration#Value]
  private val cache = new ConcurrentHashMap[Type, TypeDesc]

  /** Describes a type that is known only to reflection. */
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
  private def describe(tpe: Type, within: List[Symbol]): TypeDesc = tpe.dealias match {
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
          TypeDesc(mirror.runtimeClass(high.erasure), symbol.fullName)
        case TypeBounds(low, high) =>
          val highDesc = describe(high, symbol :: within)
          TypeDesc(highDesc.cls, symbol.fullName, Nil, Wildcard(describe(low, symbol :: within), highDesc))
        case _ =>
          symbol.fullName match {
            case NothingName => TypeDesc(Class.forName("scala.runtime.Nothing$"), NothingName)
            case NullName    => TypeDesc(Class.forName("scala.runtime.Null$"), NullName)
            // These have no class of their own
            case name @ (AnyName | "scala.AnyVal") => TypeDesc(classOf[Object], name)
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

  private def linearize(c: Class[_]): List[Class[_]] = {
    val parents = Option(c.getSuperclass).toList ::: c.getInterfaces.toList
    c :: parents.foldLeft(List.empty[Class[_]])((acc, p) => linearize(p).filterNot(acc.contains) ::: acc)
  }
}
