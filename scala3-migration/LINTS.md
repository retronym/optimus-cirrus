# Lints and rewrites to land on 2.13

The expensive part of moving to 2.13 was code that compiled and behaved differently, such as code relying on hash iteration order. Each entry here is a construct that would cause that kind of trouble, or a compile error, on Scala 3. Removing it while the monorepo is on 2.13 keeps the switch itself small.

Hash codes and hash iteration order did **not** change between 2.13.18 and 3.9.0 in any of the cases in `probes/behaviour`.

A new lint should start as a warning with a count per module, become an error for new code, and then for all code.

## Compiles, behaves differently

| Construct | What goes wrong | Found on 2.13 by | Fix |
|---|---|---|---|
| Mixed numeric types in `if`, `match`, `List(i, d)` | 2.13 converts `1` to `1.0`; Scala 3 keeps `Int`, and overloads can change | `-Wnumeric-widen` | Write `.toDouble` |
| Contravariant implicits | A different instance is chosen | `-Xsource:3-cross` adopts the new rule | Pass the instance explicitly, or remove one |
| `Serializable` without `@SerialVersionUID` | The computed ID differs, so the two builds can't read each other's data | New lint | Add the annotation with today's value |
| Lambda, lazy val and bitmap names; order of `getDeclaredFields` and `getDeclaredMethods` | Generated names and field order differ | New lint | Look up by name, or sort |
| Reflection from a runtime `Class`: `classSymbol`, `reflectModule`, `knownDirectSubclasses` | On Scala 3 classes: wrong constructor, different member order, no annotations or sealed children | Breadcrumb from `RuntimeMirror`, plus a lint | Descriptor in the companion, `MODULE$`, or Java reflection |
| Case objects and `Enumeration` values written by Jackson | Case objects fail; `Enumeration` fails before a newer Jackson | Golden JSON files | Upgrade Jackson; give case objects a serializer |
| Method names taken from stack traces | Lambda names differ | New lint | Use an explicit label |
| Type names that are stored or sent | Names built from reflection differ for nested types and objects | New lint, plus golden files | One shared name function |
| `for ((a: T, b) <- xs)` with a pattern that can fail | Error, or `MatchError` in one migration mode, where 2.13 skips | New lint | Filter explicitly |
| Override of a node with no result type | The type, and the node's property info, come from the parent | `-Xsource:3-cross` | Write the type |
| Query lambda that is not reified | The filter silently runs on the client | Alarm 101002, shown with `-P:staging:debug:true` | Rewrite the query |

## Does not compile, or fails at startup

| Construct | What goes wrong | Found on 2.13 by | Fix |
|---|---|---|---|
| `scala.reflect.runtime`, `TypeTag`, ToolBox | Crashes on the Scala 3.8+ library | New lint, banning new uses | Compile-time type descriptor, `ClassTag` or Java reflection |
| New macro definitions | Scala 2 macros can't be compiled by Scala 3 | New lint, with an allowlist | Provide both versions |
| `new { val p = 1 }` with members used later | The inferred type loses the members | New lint | Named class or explicit refinement |
| Case class companion passed as a function | It no longer extends `FunctionN` | `-Xsource:3-cross` | `Foo.apply` |
| `Any` as a type constructor argument | Kind error | To check | `type AnyConstr[X] = Any` |
| `x _` on a by-name parameter | Error | `-Xsource:3-cross` | `() => x` |
| `given` and `enum` as identifiers | Now keywords | To check | Backticks or an alias |
