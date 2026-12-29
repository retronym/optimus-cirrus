package optimus.tools.scalacplugins.entity

/**
 * Same shape as Scala213MigrationMessages in alarms, so these can move there. Numbers 20401 and up are unused today.
 */
object Scala3MigrationMessages {
  final case class Msg(id: Int, text: String) {
    def apply(args: Any*): String = s"[$id] " + text.format(args: _*)
  }

  val NUMERIC_LUB = Msg(
    20401,
    "%s is widened to %s only because another branch or element has that type. Scala 3 keeps the %1$s, so the value and its type change. Convert it explicitly.")
  val REFUTABLE_GENERATOR = Msg(
    20402,
    "This pattern skips elements that don't match. Scala 3 requires `case` before it to keep that meaning.")
  val SERIAL_VERSION_UID = Msg(
    20403,
    "%s %s is Serializable without @SerialVersionUID. The computed value depends on the compiler, so Scala 2.13 and Scala 3 processes can't exchange instances.")
  val SCALA_REFLECT = Msg(
    20404,
    "%s belongs to scala-reflect, which does not work on the Scala 3 standard library. Use a ClassTag, Java reflection or a type descriptor built at compile time.")
  val MEMBER_REFLECTION = Msg(
    20405,
    "Class.%s sees members that the compiler generates. Their names and order differ in Scala 3.")
  val COMPILER_NAME = Msg(
    20406,
    "\"%s\" matches a name that scalac generates. Scala 3 uses a different one.")
  val ILL_KINDED_ANY = Msg(
    20407,
    "Any is passed for type constructor parameter %s. Scala 3 rejects this. Pass an alias such as `type AnyK[X] = Any`.")
  val WILDCARD_SELF = Msg(
    20408,
    "Scala 3 rejects `_` as a self name. Write `this: T =>`.")
  val FOR_SOME = Msg(
    20409,
    "Scala 3 has no `forSome`. Use a wildcard type or a type parameter.")
  val MACRO_DEFINITION = Msg(
    20410,
    "Macro %s needs a second implementation for Scala 3.")
  val STACK_METHOD_NAME = Msg(
    20411,
    "The method name of a stack frame differs in Scala 3 for lambdas and local methods.")
  val VALUE_CLASS_COMPARABLE = Msg(
    20412,
    "Scala 3 rejects value class %s because it extends Comparable directly. Extend Ordered, or a trait declared as `trait C[T] extends Any with Comparable[T]`.")
  val USING_ARGUMENT = Msg(
    20413,
    "Scala 3 reads `using` as a keyword at the start of an argument or parameter list. Put it in backquotes.")
  val DO_WHILE = Msg(
    20414,
    "Scala 3 has no `do ... while`. Use a `while` loop.")
  val INFIX_SPREAD = Msg(
    20417,
    "Scala 3 rejects a spread argument after an infix method. Call the method with a dot.")
  val ABSTRACT_PROJECTION = Msg(
    20418,
    "Scala 3 rejects %s, because %s is an abstract type. Make the projected type a type parameter instead.")
  val PRIVATE_TRAIT_FIELD = Msg(
    20419,
    "Scala 3 leaves the type arguments of %s out of the class file, because it is a private member of a trait. If a library reads them by reflection, make it protected.")
  val EMPTY_ARGUMENTS = Msg(
    20415,
    "%s has overloads. If it is declared without `()`, Scala 3 applies the `()` to one of the overloads and fails. Leave it out.")
  val EMPTY_VARARGS = Msg(
    20416,
    "%s gets Nil for its repeated parameter here, but an empty ArraySeq in Scala 3. They are equal, but print and serialize differently.")
}
