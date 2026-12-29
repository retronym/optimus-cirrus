# `Query.display` on Scala 3

Without the fix described here, `Query.display(query)` compiles on Scala 3 without a warning and prints a table with no columns. `displayAsString`, `displaySafe`, `csvWrite` and the other methods that take a `Tabulator` do the same. This note explains why, compares the ways to fix it by what they ask of callers, and says which one the code uses.

**The fix:** two implicit instances in `Formatters.scala` ask for a `ClassTag` of the row type before its `TypeInfo`. No signature changes, no caller changes, and the 2.13 result stays the same.

## Root cause

A `Tabulator[-T]` knows how to turn a `T` into a table. It is contravariant, and the instance for ordinary rows needs the row's `TypeInfo`, which is invariant and lists the columns:

```scala
trait Tabulator[-T]
implicit def staticTabulator[Row: TypeInfo]: Tabulator[Iterable[Row]]
```

For a query of `Holding`, the implicit search is for a `Tabulator[Iterable[Holding]]`. By contravariance `staticTabulator[Row]` fits for any `Row >: Holding`, so the expected type gives only a lower bound. The compilers differ in when they turn that bound into a type.

| | 2.13 | Scala 3 |
|---|---|---|
| Before looking for `TypeInfo[Row]` | Solves all of the method's type parameters. `Row` becomes its lower bound, `Holding` | Solves only type parameters that occur in an earlier explicit parameter. `staticTabulator` has none, so `Row >: Holding` stays open |
| Then looks for | `TypeInfo[Holding]` | A `TypeInfo` of any supertype of `Holding` |
| Finds | The macro's `TypeInfo[Holding]` | `TypeInfo.ANY`, which has no properties |
| In the compiler | `adaptToImplicitMethod` calls `inferExprInstance` before `applyImplicitArgs` ([Typers.scala](https://github.com/scala/scala/blob/v2.13.18/src/compiler/scala/tools/nsc/typechecker/Typers.scala#L731)) | `adaptNoArgsImplicitMethod` instantiates only `tvarsInParams` ([Typer.scala](https://github.com/scala/scala3/blob/3.9.0/compiler/src/dotty/tools/dotc/typer/Typer.scala#L4544), [Inferencing.scala](https://github.com/scala/scala3/blob/3.9.0/compiler/src/dotty/tools/dotc/typer/Inferencing.scala#L390)) |

Leaving the type open is deliberate in Scala 3: a later implicit can then help to decide it. That makes covariant type classes work that 2.13 gets wrong, since 2.13 solves those to `Nothing`. It is not a bug to wait for a fix for.

Small tests support this explanation:

- With an invariant type class in the same position, both compilers find the row type.
- With `TypeInfo.ANY` no longer implicit, the columns are still missing. A macro that is expanded for the open type sees `Any`.
- With a `ClassTag[Row]` parameter first, Scala 3 finds the row type. To build a class tag it has to settle on a type, and it takes the bound. `TypeInfo[Row]` is then looked up for `Holding`.

`-Xsource:3-cross` does not report the difference. An explicit type argument, `Query.display[Query[Holding]](q)`, does not avoid it either, because the open parameter belongs to the instance.

**What else is exposed.** A contravariant type class, with a generic instance that needs an *invariant* implicit for the same parameter, where that implicit also exists for a supertype. In this repository a search found only `Tabulator`. `Packer` and `Aggregator` are contravariant and have generic instances, but the implicit those need is itself contravariant, and neither has an instance for `Any`.

## Options

Each option was tried on 22 kinds of call with both compilers, using the real `Query` and `TypeInfo` types and a simplified `Tabulator`. The calls cover queries of classes, pairs and maps, joins, grouped queries, proxies, plain collections, helper methods and user-supplied instances. Without a fix 17 of the 22 give a different result on Scala 3.

| Option | Same result on both compilers | What callers notice |
|---|---|---|
| **1. Ask for a `ClassTag` first** | 22 of 22, and the same as 2.13 today | Nothing |
| 2. Make `Tabulator` invariant, with one instance per kind of query | 22 of 22, but two of those compile on neither | `display` of a user's own `Query` subclass, or of a `Range`, stops compiling. An instance a user wrote for a base class is no longer used for `List[Derived]`, with no error |
| 3. Take the row type from the argument, `display[T](q: Query[T])` | 22 of 22 | Helpers with a `[S: TableDisplay.Tabulator]` bound, and explicit type arguments, stop compiling. The same change for base-class instances. Each of the 20 or so methods needs overloads, and `display2` to `display5` need one per combination |
| 4. Find the instance with a macro on Scala 3 only | Right on all 22 on Scala 3 | Nothing, but there are two definitions of the priority rules to keep equal |

Two further ideas do not work. An invariant `Tabulator` that finds the row through `S <:< Query[T]` leaves the same type open. Making `TypeInfo.ANY` non-implicit does not bring the columns back.

## What the code does

Option 1. One instance comes ahead of `staticTabulator` and one ahead of `queryTabulator`. Each takes a `ClassTag` first and then calls the existing one:

```scala
implicit def knownRowTabulator[Row](implicit rowClass: ClassTag[Row], info: TypeInfo[Row]): Tabulator[Iterable[Row]] =
  staticTabulator[Row](info)
```

The existing instances stay as the fallback. A helper such as `def show[T: TypeInfo](q: Query[T])` has no class tag for `T`, and works through them as before.

Both compilers use the same source, and the output on 2.13 does not change, so this can land on 2.13 before the migration.

**What it rests on.** The `ClassTag` is never used at run time; it is there so that the type is instantiated early on Scala 3. The language specification does not guarantee that. The compiler's source describes it as intended behaviour and has kept it for compatibility, but a later release could change it, and again there would be no error. `TabulatorTest` is there to catch that, so it has to run on both compilers.

Option 2 is the better design if `Tabulator` is ever reworked, because it depends on nothing subtle. It is not worth breaking callers for now.

## `_1` and `_2` columns

Scala 3 gives every case class public methods `_1`, `_2` and so on. `TypeInfo` treats public methods without parameters as properties, so a query of `Row(portfolio, quantity)` would have four columns on Scala 3. This reaches further than `display`, because `TypeInfo.propertyNames` is what the rest of PriQL uses as the list of a row's fields.

`TypeInfoUtils` leaves these methods out. They remain properties of tuples, and of a class with a parameter of that name. The rule is the same on both compilers, so on 2.13 it also leaves out a `def _1` that someone wrote by hand in the body of a case class. This repository has none.

## Tests

- `TypeInfoPropertiesTest` in `core` and `TabulatorTest` in `priql` have 26 tests of the columns for each kind of row, for `display`, `displaySafe` and CSV. `probes/display` runs them on both compilers. Without the two fixes, 20 of them fail on Scala 3 and none on 2.13.
- All 46 runs of the example programs print the same on both compilers.

## Left to do in the monorepo

- Count contravariant type classes with the shape described under *What else is exposed*. A lint can find them.
- Look for a hand-written `_1` in the body of a case class.
