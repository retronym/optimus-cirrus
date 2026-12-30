# Whitebox macros

A whitebox macro may return a more precise type than it declares, and the typer uses that type. As an implicit, it can also fix type parameters, or fail so that the search goes on. A blackbox macro can do none of this. Scala 3 can't expand either kind of Scala 2 macro, so both need a second definition. For whitebox macros, callers may also need attention.

## In this repo

Nine files use the whitebox `Context`, for 19 macros. Eight of the 19 need it for their callers to compile.

| Macros | Is whitebox needed? | On Scala 3 |
|---|---|---|
| `Query.pivotOn`, `pivotOnTyped`, and `addRowField`, `addPivotField`, `groupOn`, `groupOnTyped` on the pivot table | Yes. Declared as `Any`; the result has a class made from the fields that the lambda names | `transparent inline`. Callers compile unchanged |
| `DynamicValueSetMacro.findPredefinedValues`, `findCaseObjectInstances` | Yes. Declared as `Any`; the result is a `Seq` of the enclosing object's element type | `transparent inline` |
| `Splicer.changeOwner` | Only inside other macros, to keep the owners in a tree right | Not needed. A quote has the right owner |
| `PluginMacros.findInheritPropertyInfoForCompoundKey` | No | `transparent inline` here, though the declared type is enough |
| `MethodPosition.position`, `TypeInfo.summon`, `typeInfo` | No. The type is known before the macro runs | `inline`, as an implicit for the first two |
| `PluginMacros.getIsCollection`, `MiscUtils.codeString`, `codeBetweenComments`, `StringTyping.methodFrameString`, `objectMethodFrameString` | No. They return the type they declare | `inline` |
| `Namer.named` in stratosphere | No. It returns a `String` | Not ported |

The buildtool uses none. PriQL's own query macros are blackbox. `new { }` rows depend on a related feature, structural types: `map` has to be `transparent inline` to keep the members of such a row.

## In libraries

The export uses none of these directly. The monorepo may. This table is general knowledge, and nothing was ported to check it.

| Use | Scala 2 examples | On Scala 3 |
|---|---|---|
| Compute a type from a case class | shapeless `Generic`, `LabelledGeneric` and all that is derived from them, such as circe's generic module | `Mirror`, which the compiler supplies, with `derives`. shapeless 3 is a new API on top of it. circe's own `deriveDecoder` exists for both compilers |
| Derive a type class | Magnolia 1.1 | `inline given` with `Mirror`. Magnolia has a Scala 3 version with a similar API |
| Calculate with literal types | shapeless `Nat` and `Witness`, singleton-ops | Literal types, `ValueOf` and `scala.compiletime.ops` |
| Records, or an object with members read from a schema | shapeless records, structural types made by a macro | Named tuples, or `Selectable` with `transparent inline` |
| Keep facts about an expression in its type | Quill's `quote`, which keeps the query for compile time; Chimney's transformer options | `inline` and `transparent inline`. Quill for Scala 3 is a separate implementation |
| Add members to a class, with a macro annotation | simulacrum, Monocle's `@Lenses`, data-class, Scio's `@BigQueryType` | No equivalent. `MacroAnnotation` is experimental, and other code can't see the members it adds. Use source generation, a compiler plugin, or a language feature such as `derives` |
| Patterns made by an interpolator, such as `case json"..."` | Quasiquotes, JSON interpolators | `transparent inline` for `unapply`, or an extractor without a macro |
| No need for whitebox | Assertions in ScalaTest, specs2 and uTest; scala-async | `inline`, or a compiler phase for async |

Of the 379 Scala 2.13 library jars in one developer's caches, 39 refer to the whitebox `Context`. That includes older versions of the same library, and test and tracing libraries that don't depend on the more precise type.

## What this means for the migration

- **Only the interface matters to callers.** They compile unchanged when the 2.13 macro and the `transparent inline` method return types with the same members.
- **`transparent inline` is not a full replacement.** The expansion has to be typed code. It can't define members for code elsewhere, so macro annotations are the hard case.
- **For an implicit, choose the modifier with care.** A `transparent inline given` that reports an error is skipped and the search goes on. A plain `inline given` is chosen first and expanded later, so its error stops the compile.
- **Direct use of shapeless has no form that both compilers accept.** Put it behind a type class of your own, with an instance for each compiler. If much code uses it, that is a work item of its own.
- **IntelliJ shows the declared type** unless compiler-based highlighting is on. [LANGUAGE.md](LANGUAGE.md) suggests limiting `transparent inline` to libraries.

First step on 2.13: change each whitebox `Context` to the blackbox one, a module at a time, and compile all users. The macros that still compile need only `inline`. The others are the list to plan for. Then search for macro annotations and imports of `shapeless`.
