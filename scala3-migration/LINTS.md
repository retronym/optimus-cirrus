# Lints and rewrites to land on 2.13

The expensive part of moving to 2.13 was code that compiled and behaved differently, such as code relying on hash iteration order. Each entry here is a construct that would cause that kind of trouble, or a compile error, on Scala 3. Removing it while the monorepo is on 2.13 keeps the switch itself small.

Hash codes and hash iteration order did **not** change between 2.13.18 and 3.9.0 in any of the cases in `probes/behaviour`.

`probes/lints` has a working compiler plugin with 19 new lints, numbered below. Counts are for nine modules here: `scala_compat`, `collections`, `core_macro`, `spray_json`, `utils`, `breadcrumbs`, `instrumentation`, `core` and `priql`. Stock 2.13.18 already reports most code that won't compile; the gaps are mostly code that behaves differently. The rewrites with a quick fix ran on an example file: 2.13 output was unchanged and Scala 3 printed the same. They have not been applied to the repo.

The lints that moved the code from 2.12 to 2.13, `Scala213MigrationMessages` and `PostTyperCodingStandardsComponent`, are the pattern to follow.

A new lint should start as a warning with a count per module, become an error for new code, and then for all code.

## Compiles, behaves differently

| Construct | What goes wrong | Found on 2.13 by | Fix |
|---|---|---|---|
| Mixed numeric types in `if`, `match`, `List(i, d)` | 2.13 converts `1` to `1.0`; Scala 3 keeps `Int`, and overloads can change | New 20401: 1 hit. `-Wnumeric-widen` also finds it, among 129 warnings | Quick fix: `.toDouble` |
| Contravariant implicits | A different instance is resolved | `-Xsource:3-cross` applies the new rule on 2.13. A dump of resolved implicits under both rules found no difference here in about 297,000 references | Pass the instance explicitly, or remove one |
| Mapping a sorted map with `.apar`, or with another use of `BuildFrom` and `optimus.scalacompat.collection`, to keys that have no `Ordering` | 2.13 returns an `Iterable` of all pairs, Scala 3 a `Map`, so pairs with equal keys are dropped. [SORTEDMAP.md](SORTEDMAP.md) has the cause | Not covered, by `-Xsource:3-cross` either. `probes/implicits`: none | Convert to the type you want before `.apar`, or define an `Ordering` |
| Arithmetic passed to an overloaded method, such as `at("", 7 / 2)`, where every overload takes a `Double` or `Long` there | 2.13 calculates in the parameter's type, giving 3.5. Scala 3 calculates in `Int` and then converts, giving 3.0. A product can overflow | Not covered, by `-Wnumeric-widen` either. `probes/implicits`: 1 in OBT, harmless | Convert an operand: `7 / 2.0`, `n * 1000L` |
| `Int` arithmetic where a `java.lang.Long` is expected, such as `counts.put(k, n - 1)` | The reverse: 2.13 calculates in `Int`, which can overflow, and Scala 3 in `Long` | Not covered. `probes/implicits`: 1 in `breadcrumbs`, harmless | Convert an operand: `n - 1L` |
| `for { x <- xs; y = f(x) } ...`, where `f` or the body has side effects | 2.13 calls `f` for every element first. `-source:3.9` runs the body after each. The result is the same if neither has effects | Not covered. No warning at `-source:3.0-migration`, which keeps the old order. `probes/implicits`: 26 in OBT | Write out `map` and `foreach` where the order matters |
| `for ((a, b) <- xs)`, where an element can be `null` | 2.13 skips it. `-source:3.9` throws a `MatchError` | Not covered | Filter out `null` first |
| An implicit parameter or val inside the scope of another that also fits | `-source:3.9` resolves to the inner one, 2.13 to the more specific one | Not covered. No warning at `-source:3.0-migration`. `probes/implicits`: none in OBT; the platform is not compiled at 3.9 yet | Pass the instance explicitly, or give both the same name |
| Implicit such as `implicit def st[R: TypeInfo]: Tabulator[Iterable[R]]`, where `Tabulator[-T]` is contravariant | Scala 3 can infer `Any` for `R`, where 2.13 infers the row type. `Query.display` then prints no columns | Not covered, by `-Xsource:3-cross` either. Look for contravariant type classes whose generic instances need an invariant implicit for the same type | Add a `ClassTag` of the type as the first implicit, or make the type class invariant. See [TABULATOR.md](TABULATOR.md) |
| Reflection that treats every public method without parameters as a property | On Scala 3 a case class also has `_1`, `_2` and so on. `TypeInfo.propertyNames` then lists them, and `Query.display` prints them as columns | Look for `getMethods` filtered by parameter count | Exclude these names, except on tuples |
| `DelayedInit`, including every `LegacyOptimusApp` | It has no effect on Scala 3: the body runs in the constructor, before `main` parses the command line | Not covered; find classes that inherit `DelayedInit` | Rewrite to `OptimusApp` with `run()`. Until then the plugin phase `optimus_delayedinit` keeps the old order |
| `type a = b @getter`, an alias that sets the target of an annotation | On Scala 3 the `@getter` in an alias has no effect, so the annotation is not on the member that reflection reads | Not covered; three aliases in `platform` and one in `core`, found by a schema test | Put `@getter` on the annotation class. A Java annotation can't have it, so there the plugin does it |
| `Serializable` without `@SerialVersionUID` | The computed ID differs, so the two builds can't read each other's data | New 20403: 1,160 hits. It also lists classes that are never serialized | Tool adds the ID that 2.13 computes, once the fields match too |
| Private field used by a companion or inner class, in a class with `@SerialVersionUID` | 2.13 renames the field, Scala 3 doesn't. Data written by the other build deserializes to zero or null, with no error | Not covered. `probes/exchange` lists the classes whose fields differ | `private[pkg]` keeps the name on both |
| `private val` of a trait with a generic type, read by reflection | In classes that extend the trait, Scala 3.9.0 writes the field without its type arguments: a raw `List`. args4j then fails with "No OptionHandler is registered" | New 20419, only for members with an annotation: 3 hits in the buildtool. One failed; the other two name an args4j handler explicitly | `protected val`, which keeps the type |
| `A with B` as a parameter, field or result type, where neither extends the other | 2.13 erases to the first, Scala 3 may erase to another, so calls between the two builds fail when run | Not covered by a lint. `probes/core3/LinkCheck.java` lists the broken calls in class files | Put first the type that Scala 3 erases to |
| `classOf` of a class in `scala-reflect` or `scala-compiler` | Those jars are absent on Scala 3, so the enclosing object fails to load | Not covered by a lint. `LinkCheck.java` finds it | Use the name as a string |
| Lambda, lazy val and bitmap names; order of `getDeclaredFields` and `getDeclaredMethods` | Generated names and field order differ | New 20405 (38 hits) for member lists; new 20406 (2 hits) for names in string literals | Look up by name, or sort |
| Reflection from a runtime `Class`: `classSymbol`, `reflectModule`, `knownDirectSubclasses` | On Scala 3 classes: wrong constructor, different member order, no annotations or sealed children | The agent's `optimus.monitor.scalaReflection`, plus a lint | Descriptor in the companion, `MODULE$`, or Java reflection |
| Case objects and `Enumeration` values written by Jackson | Case objects fail; `Enumeration` fails before a newer Jackson | Golden JSON files | Upgrade Jackson; give case objects a serializer |
| Method names taken from stack traces | Lambda names differ | New 20411: 16 hits, mostly for display, so advisory only | Use an explicit label |
| Type names that are stored or sent | Names built from reflection differ for nested types and objects | New lint, plus golden files | One shared name function |
| `for ((a: T, b) <- xs)` with a pattern that can fail | Error, or `MatchError` in one migration mode, where 2.13 skips | New 20402: 0 hits | Quick fix: write `case` in the generator, which both compilers accept |
| Override of a node with no result type | The type, and the node's property info, come from the parent | `-Xsource:3-cross` | Quick fix writes the type; 121 hits |
| Query lambda that is not reified | The filter runs on the client, with no error | Alarm 101002, shown with `-P:staging:debug:true` | Rewrite the query |
| Varargs call without arguments, such as `f()` where `f(xs: String*)` | `xs` is `Nil` on 2.13 and an empty `ArraySeq` on Scala 3. They are equal, but print and serialize differently | New 20416: 10 hits in the buildtool, one of which changed a printed result | Pass a value such as `Nil` to another overload, use an existing empty value, or leave it if the argument is never printed or stored |
| Companion of a value class with side effects, such as `val suffix = config.getString(...)` in `Host` | `Host("x")` is a plain `new` on 2.13. Scala 3 calls the companion, so its fields are initialised much earlier, and a failure there breaks code that never used them | Not covered; found by the DAL round trip. A lint can list value class companions with a `val` that isn't a constant | `lazy val` |

## Does not compile, or fails at startup

| Construct | What goes wrong | Found on 2.13 by | Fix |
|---|---|---|---|
| `scala.reflect.runtime`, `TypeTag`, ToolBox | Crashes on the Scala 3.8+ library | New 20404: 178 hits in 23 files | Import `optimus.reflect` instead, if the module can depend on it. For stored data a compile-time type descriptor, otherwise `ClassTag` or Java reflection where they are enough |
| New macro definitions | Scala 2 macros can't be compiled by Scala 3 | New 20410: 120 definitions | Provide both versions |
| Type inferred from branches such as `if (c) Tree.Empty else Tree.Node(l, r)`, then stored or sent by name | Scala 3 leaves `Product` and `Serializable` out of the inferred type, so its `TypeInfo` name changes | Not covered; found by the golden names | Write the type |
| `A#Out`, where `A` is a type parameter or another abstract type | "Not a legal path", and only once every file type-checks. `-Xsource:3` gives no warning | New 20418: 41 hits in the buildtool, the lines rejected by Scala 3 | Make the projected type the type parameter: `def get[T](k: Key { type Out = T }): T` instead of `def get[K <: Key](k: K): K#Out` |
| `s format (xs: _*)`, a spread argument after an infix method | Syntax error; `-Xsource:3` gives no warning | New 20417: 4 hits in the buildtool | Call with a dot |
| Structural call to a method with an array parameter | 3.9.0 crashes, with a `MatchError` on `JavaArrayType` (`probes/obt/repros`) | `-feature` lists structural calls | Java reflection |
| `scala.compat.java8` | There is a Scala 3 build, but 2.13 already has everything in it | Not covered | `scala.jdk.OptionConverters` and lambdas, which need no library |
| `import coursier._`, or any wildcard import of a library that has only a 2.13 build with macros | Scala 3 needs `scala-reflect` on the compile class path to read the signatures | Not covered | Add the jar for compiling only |
| A lambda parameter with a type but no parentheses, such as `{ x: Int => ... }` | Syntax error | `-Xsource:3`: 7 hits in the buildtool | `{ (x: Int) => ... }` |
| `do ... while` | Syntax error; `-Xsource:3` gives no warning | New 20414: 1 hit in the buildtool | `while` |
| `x.toString()`, where the class declares `toString` without `()` and has overloads | Scala 3 applies the `()` to an overload | New 20415: 1 hit in the buildtool. It also reports overloaded methods declared with `()`, which are fine | Leave out the `()` |
| `new { val p = 1 }` with members used later | The inferred type loses the members | `-Xsource:3`: 1 hit | Named class or explicit refinement |
| Case class companion passed as a function | It no longer extends `FunctionN` | `-Xsource:3-cross`: 2 hits | `Foo.apply` |
| `Any` as a type constructor argument | Kind error | New 20407: 0 hits left | `type AnyConstr[X] = Any` |
| `x _` on a by-name parameter | Error | `-Xsource:3`: 106 hits, all in `core` | Quick fix: `() => x` |
| `given` and `enum` as identifiers | Now keywords | `-Xsource:3`: 8 hits | Quick fix: backticks, or an alias |
| `using` as the first argument or parameter name, such as `@JsonSerialize(using = ...)` | Syntax error. The parser then stops before the plugin runs, so other files report missing `.info` members too. `-Xsource:3` gives no warning | New 20413: 2 hits | Quick fix: backticks |
| `implicitly[Manifest[(A, B)]]` where `A` and `B` are type parameters | Scala 3 has no manifest for it | Not covered; 9 in `dal_client` | `Manifest.classType` |
| `val refs = new Refs[Ref]` where `Ref` extends `refs.Linked` | Cyclic reference | Not covered; two in `platform` | Write the type |
| `{ _: R =>` as a self type | Error | New 20408: 3 hits | Quick fix: `this: R =>` |
| `forSome` | Error | New 20409: 2 hits | Wildcard types |
| `val (a: T, b) = x` where the pattern can fail | Error if `T` is narrower than the value's type | `-Xlint:valpattern`: 69 in `priql` | Match explicitly. A cast differs: it lets `null` through, where the pattern throws |
| Value class that extends `Comparable` directly | 3.9 rejects it: a compiler bug, only for `Comparable`. The compiler treats it as allowed for value classes, then its class file's own signature overrides that | New 20412. Three found by compiling | `Ordered`, or a universal trait that extends `Comparable` |
| Case class with a private constructor | `apply` and `copy` become private too at `-source:3.9`. If the companion has another `apply` that fits, calls compile and use that one: 2 in OBT | `-Xsource:3` | Where the class is `private[pkg]`, the same modifier on the constructor. Otherwise a factory method in the companion |
| Implicit with an inferred result type | Not found, or a cyclic reference. Caused nearly all of `spray_json`'s 100 errors | `-Xsource:3` | Write the type |
| Argument passed explicitly to a context bound | Error for library methods built by Scala 3 | Not covered | Leave it out, or make the instance a local implicit |
| `(x: @unchecked) match { case i: Array[Int] => new C(i): C[T] }` | Matching an array type tells Scala 3 nothing about `T` | Not covered; one place in `priql` | Name the type argument and cast |
| Type names imported by two wildcards | Ambiguous, for example `Type` from both ASM and `scala-reflect` | Not covered | Hide one: `{Type => _, _}` |
| `println(a, b)`, where `println` is overloaded | Scala 3 does not turn the arguments into a tuple | `-Xlint:adapted-args`; two in the examples | `println((a, b))` |
| `class Args; object Args extends App[Args]`, where `App` has an implicit `Manifest` member | The object finds itself when it looks for the manifest | Not covered; one in the examples | Make the member non-implicit |
| Implicit found through a package prefix | Not found | `-Xsource:3`: 3 hits | Import it |
| `x.foo = y`, where only an implicit class has `foo_=` | "Reassignment to val" | Not covered; 3 in `dal_client` | `x.foo_=(y)` |
| Extension method called on a class that has a `private[pkg]` member of the same name | Scala 3 stops at the member it can't use | Not covered; 6 in `platform_profiler` and `dal_client` | Call the implicit class explicitly |
| Case class that inherits a `copy` with default arguments | The generated `copy` clashes with it | Not covered; one in `dal_core` | Write a private `copy` |
| `protected[x]` member that overrides or implements a `private[x]` one, or the reverse | The typer accepts it. A later phase finds that access got weaker, but only reports it under `-Ycheck:all` | Not covered; 8 in `dal_client` and `platform`, one in `core` | Use the same modifier on both |
| Tweak handler `foo_:=` whose result is not exactly `Seq[Tweak]`, or whose parameters differ from the node's | The loom agent can't find it. 2.13 without loom accepts subtypes such as `List[Tweak]` | An error in loom mode, on 2.13 and 3 | Correct the types |
| Inherited method declared again without a body | Hides the concrete one, so `super.m` in a subclass fails | Not covered; 2 found | Delete the declaration |
| `x.asInstanceOf[{ def m: T }].m` | Needs an import that 2.13 lacks | `-feature` lists structural calls | Java reflection |
| `xs.minBy { case ... => n }` | Ambiguous `Ordering` when the result type is inferred | Not covered; one in `platform_profiler` | `minBy[Int]` |
| `import u.{X => _}`, where `u` has no `X` | Error, even though the import only hides it | Not covered; needed for `optimus.reflect` only | Delete the clause |
| `BitSet.map` with a closure that calls nodes | Works. The 2.13 plugin fails with an internal error, as `AutoAsyncComponent` asks `BuildFrom` for `buildFromBitSetOps`, which is called `buildFromBitSet` | Internal error on 2.13 | `toSeq.map(...)`, or fix the name in the plugin |
| `scala.tools.nsc.interpreter`, `ToolBox` | No Scala 3 counterpart with the same API | New 20404 for the toolbox | Decide per use. Here: the profiler's console and one test utility |

`-Xlint` as a whole gives a false error in `priql`; use `-Xlint:-missing-interpolator,_`.
