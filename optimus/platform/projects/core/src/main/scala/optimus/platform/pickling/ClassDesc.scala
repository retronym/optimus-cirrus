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

import optimus.platform.annotations.internal.ClassRecord

import scala.annotation.tailrec
import scala.reflect.NameTransformer

/**
 * What a stored entity, event or embeddable declares itself, as the entity plugin recorded it. Inherited members are not
 * included, because a parent in another module can change without this class being compiled again.
 *
 * @param tpe     the class itself. Its type arguments are its own type parameters
 * @param parents the parents that are, or extend, an entity, event or embeddable, in source order
 * @param members in source order. For an embeddable, the constructor parameters
 */
final case class ClassDesc(
    kind: ClassDesc.Kind,
    tpe: TypeDesc,
    annotations: List[AnnotationDesc],
    parents: List[TypeDesc],
    members: List[MemberDesc]) {

  /** The member that is stored under this name. */
  def stored(name: String): Option[MemberDesc] = members.find(m => m.isStored && m.storedName == name)
}

/**
 * @param tpe         as declared: a type parameter of the class is a [[TypeDesc.Parameter]]
 * @param annotations `@key`, `@indexed` and `@projected`, and `@stored` if it has `childToParent = true`
 */
final case class MemberDesc(name: String, role: MemberDesc.Role, tpe: TypeDesc, annotations: List[AnnotationDesc]) {
  def isKey: Boolean = annotations.exists(_.name == "optimus.platform.key")
  def isStored: Boolean = role == MemberDesc.Stored || role == MemberDesc.Backed

  /** The name and type under which an entity or event stores the member. */
  def storedName: String = if (role == MemberDesc.Backed) s"backed$$$name" else name
  def storedType: TypeDesc =
    if (role == MemberDesc.Backed) TypeDesc(classOf[Option[_]], "scala.Option", tpe :: Nil) else tpe
}

object MemberDesc {
  sealed trait Role
  case object Stored extends Role

  /** A `@backed` def. If it is tweaked, `backed$name` stores its value, as an `Option` of the type given here. */
  case object Backed extends Role

  /** A `@key` def, which is computed from stored members. */
  case object Computed extends Role

  /** A `val` of an embeddable that is not in the first parameter list. It is part of the shape, but it is not stored. */
  case object Extra extends Role
}

/** @param args those that are written in the source. [[value]] has the defaults too. */
final case class AnnotationDesc(name: String, args: Map[String, Any]) {
  def value(arg: String, in: Class[_]): Any = args.getOrElse(arg, in.getMethod(arg).getDefaultValue)
}

/**
 * Reads the text in [[ClassRecord]]. Both entity plugins write it, so this is the only description of the format.
 * Names are encoded, so none contains the punctuation used here.
 *
 * {{{
 * record     = head, parents, member*              each a string of its own
 * head       = kind [":" type] {" " annotation}    kind: entity, event or embeddable. The type is that of the class, if it
 *                                                  is more than the name of the class file
 * parents    = [type {" " type}]
 * member     = name " " role " " type {" " annotation}      role: s (stored), b (backed), c (computed), x (extra)
 * annotation = name ["(" arg "=" literal {"," arg "=" literal} ")"]
 *
 * type       = "_(" low "," high ")"               an unknown type argument, by its bounds
 *            | "#" index "(" bounds ")"            a type parameter of the class
 *            | "&" class "(" type {"," type} ")"   an intersection. The class is that of its erasure
 *            | ["~"] class ["[" type {"," type} "]"] ["^" name | "=" class]
 *                                                  "~": existential. "^": what a value class wraps. "=": the owner of
 *                                                  an enumeration value
 * class      = name ["|" name]                     the Scala name, and that of the class file if it is different
 * }}}
 */
object ClassDesc {
  sealed trait Kind
  case object Entity extends Kind
  case object Event extends Kind
  case object Embeddable extends Kind

  private val known = new ClassValue[Option[ClassDesc]] {
    override def computeValue(cls: Class[_]): Option[ClassDesc] = read(cls)
  }

  /** None if the class is not stored, or was compiled before plugins wrote records. */
  def of(cls: Class[_]): Option[ClassDesc] = known.get(cls)

  /**
   * The type under which an entity or event stores a property, which it may inherit. None if a class without a record
   * may declare it.
   */
  private[optimus] def storedType(cls: Class[_], name: String): Option[TypeDesc] = {
    def withParents(tpe: TypeDesc): List[TypeDesc] =
      tpe :: of(tpe.cls).toList.flatMap(_.parents).flatMap(p => withParents(p.instantiate(tpe.args)))
    // Type parameters become their upper bounds, as in the property infos of the companion
    def self = TypeDesc(cls, cls.getName, of(cls).toList.flatMap(_.tpe.args).map(_.instantiate(Nil).form).collect {
      case TypeDesc.Wildcard(_, high) => high
    })
    lazy val seenAs: Map[Class[_], TypeDesc] = withParents(self).reverseIterator.map(t => (t.cls: Class[_]) -> t).toMap
    val member = name.stripPrefix("backed$")
    def find(classes: List[Class[_]]): Option[TypeDesc] = classes match {
      case c :: rest =>
        of(c) match {
          case Some(desc) =>
            desc.stored(name) match {
              case Some(m) => seenAs.get(c).map(t => m.storedType.instantiate(t.args))
              case None    => find(rest)
            }
          case None => if (c.getDeclaredMethods.exists(_.getName == member)) None else find(rest)
        }
      case Nil => None
    }
    find(TypeDesc(cls, cls.getName).superclasses)
  }

  private[optimus] def read(cls: Class[_]): Option[ClassDesc] =
    Option(cls.getDeclaredAnnotation(classOf[ClassRecord])).map(r => read(r.value.toList, cls))

  private def read(record: List[String], cls: Class[_]): ClassDesc = record match {
    case head :: parents :: members =>
      val loader = cls.getClassLoader
      val first :: annotations = words(head)
      val (kind, tpe) = first.split(':') match {
        case Array(kind)       => kind -> TypeDesc(cls, cls.getName)
        case Array(kind, self) => kind -> new TypeReader(self, loader).read()
      }
      ClassDesc(
        kind match {
          case "entity"     => Entity
          case "event"      => Event
          case "embeddable" => Embeddable
        },
        tpe,
        annotations.map(annotation),
        words(parents).map(new TypeReader(_, loader).read()),
        members.map(member(_, loader))
      )
    case _ => throw new IllegalArgumentException(s"Not a class record: $record")
  }

  private def words(s: String): List[String] = s.split(' ').toList.filter(_.nonEmpty)

  private def member(s: String, loader: ClassLoader): MemberDesc = {
    val name :: role :: tpe :: annotations = words(s)
    MemberDesc(
      NameTransformer.decode(name),
      role match {
        case "s" => MemberDesc.Stored
        case "b" => MemberDesc.Backed
        case "c" => MemberDesc.Computed
        case "x" => MemberDesc.Extra
      },
      new TypeReader(tpe, loader).read(),
      annotations.map(annotation)
    )
  }

  private def annotation(s: String): AnnotationDesc = s.stripSuffix(")").split('(') match {
    case Array(name)       => AnnotationDesc(name, Map.empty)
    case Array(name, args) => AnnotationDesc(name, args.split(',').map(argument).toMap)
  }

  private def argument(s: String): (String, Any) = {
    val Array(name, value) = s.split('=')
    name -> (value match {
      case "true"  => true
      case "false" => false
      case n       => n.toInt
    })
  }

  private class TypeReader(s: String, loader: ClassLoader) {
    private var i = 0

    def read(): TypeDesc = {
      val desc = tpe()
      if (i != s.length) fail()
      desc
    }

    private def fail() = throw new IllegalArgumentException(s"Not a type, from position $i: $s")
    private def accept(c: Char): Boolean = {
      val found = i < s.length && s.charAt(i) == c
      if (found) i += 1
      found
    }
    private def expect(c: Char): Unit = if (!accept(c)) fail()

    private def word(): String = {
      val start = i
      while (i < s.length && "()[],|^=&~#".indexOf(s.charAt(i).toInt) < 0) i += 1
      if (i == start) fail()
      s.substring(start, i)
    }

    private def types(end: Char): List[TypeDesc] = {
      @tailrec def loop(acc: List[TypeDesc]): List[TypeDesc] = {
        val all = tpe() :: acc
        if (accept(',')) loop(all) else { expect(end); all.reverse }
      }
      loop(Nil)
    }

    private def tpe(): TypeDesc =
      if (s.startsWith("_(", i)) {
        i += 2
        val low :: high :: Nil = types(')')
        TypeDesc.wildcard(low, high)
      } else if (accept('#')) {
        val index = word().toInt
        expect('(')
        TypeDesc.parameter(index, types(')').head)
      } else if (accept('&')) {
        val erased = cls()
        expect('(')
        erased.copy(form = TypeDesc.Intersection(types(')')))
      } else {
        val existential = accept('~')
        val desc = cls()
        val args = if (accept('[')) types(']') else Nil
        if (desc.name == ArrayName && args.nonEmpty) TypeDesc.array(args.head)
        else
          desc.copy(
            args = args,
            form =
              if (accept('^')) TypeDesc.ValueClass(word())
              else if (accept('=')) TypeDesc.EnumValue(cls())
              else if (existential) TypeDesc.Existential
              else TypeDesc.Plain
          )
      }

    private def cls(): TypeDesc = {
      val name = word()
      val file = if (accept('|')) word() else name
      TypeDesc.named(name).getOrElse(TypeDesc(Class.forName(file, false, loader), name))
    }
  }

  private val ArrayName = "scala.Array"
}
