# Scala 3 migration: spike and plan

Status: spike, finished. [HANDOVER.md](HANDOVER.md) sums it up and lists the first steps in the monorepo. Measurements were taken with Scala 2.13.18 and 3.9.0 on JDK 21; `probes/` reproduces them. Official guidance is from the [Scala 3 migration guide](https://docs.scala-lang.org/scala3/guides/migration/).

## Constraint

User code cross-compiles on Scala 2.13 and Scala 3 from one source tree, on main, for the whole migration. Version-specific source folders are allowed in places. A forked migration branch is ruled out because drift across the monorepo is unmanageable.

The repo has done this once already for 2.12 to 2.13: `scala-2.12/` and `scala-2.13/` folders, `@staged` conditions, `scala_compat` shims, and a source rewriter in `stagingplugin`. The same mechanisms carry over.

## What the spike found

### The entity plugin can be ported to a stock Scala 3 compiler

`entityplugin` rewrites trees before typer, hooks into typer through analyzer and macro plugins, and leans on scalac's `async` phase. Scala 3 has no equivalent of the last two.

`probes/plugin` is a small *standard* plugin that passes on released 3.9.0 and 3.10.1. The interactive compiler check runs on 3.9.0 only, and 3.3.7 lacks the plugin entry point it uses. A phase between `parser` and `typer` adds the `Entity` parent and companion; property infos get their types by inference from an eta-expanded lambda; `$queued` appears through a `DenotTransformer` after pickler; a late phase writes `@loom` once lambda names are final.

It covers parameters, defaults, overloads, type parameters, access modifiers, overrides, trait super calls, user-written companions, separate compilation, the API that Zinc extracts, and the interactive compiler. Things to know:

- dotc drops `@node` from `val` getters, where the agent expects it, so the plugin has to restore it.
- A private node called through an `inline` method works, but such calls run one after another until the agent handles inline accessor names.
- `probes/simplecalcs` compiles `SimpleCalcs.scala` unchanged on 3.9.0 and runs it under the real agent, on `core` built by 2.13. All 25 results match 2.13, including tweaks. 2.13 code can't yet tweak a Scala 3 entity's properties, because the property infos are private fields there; the plugin would have to make them public.
- `probes/objects` covers entity objects and nodes overridden in subclasses, on `core` built by each compiler, and an object that shares its name with an entity class. All 43 results match, including tweaks, caching, concurrency, and nodes called while an object or companion initialises.
- `probes/autoasync` covers collection methods whose closures call nodes, and methods with a variant that takes node functions. All 44 results match, and the same calls run in parallel, in order or as a node variant.
- `probes/metadata` compiles a small module once and then three edits of it. The files that list its entities equal those of 2.13 after each step, and those of a clean build.
- `probes/nested` covers entities inside classes, traits, case classes and package objects, and tweak handlers. All 59 results match, across separate compilation too, as do the 57 property infos and the metadata file. The outer instance counts towards equality, and all outer instances share one set of property infos, so a property tweak applies to every one of them.
- `probes/platform3` takes 276 files (26,610 lines) from the dal, platform and profiler modules through every Scala 3 phase, with small source changes in 12 of them. Every reference in the class files resolves, except to two classes of the JDK's attach module, which the checker doesn't load. It then drives `ScenarioMap` from UI handlers on a dependency tracker, with the same 13 results as 2.13, including which nodes are recomputed.
- `probes/stored` covers `@stored` entities, embeddables and the metadata files that list them. The repo's own naming tests run unchanged on a Scala 3 build: 194 of 198 names equal the golden files from 2.13, and the other four come from two types that Scala 3 infers differently. Property flags, stored values, equality and embeddable tags match too.
- `probes/data` covers what queries and the node cache need from the plugin: columns for `@projected` fields, `@reified` methods inside queries, and equality and interning of embeddables. All 33 results match, including the SQL for 11 queries.
- `probes/platform-full` compiles all eight dal, platform and profiler modules, with keys, indexes, events and references between entities. See below.
- **A missing piece of the plugin can give wrong numbers without an error.** 2.13 links the property of an overriding node to the ones it overrides. With those links left out, a tweak of the property in the parent class skips the subclass, and the program runs to the end. Each phase of the 2.13 plugin needs a test that compares results, not only one that compiles.
- The interactive compiler fails if a plugin schedules against a phase it lacks, so the plugin offers only its first phase there.
- Phases before typer work but are undocumented. We want a test or agreement upstream.

`probes/zinc` also edits code that uses the plugin, under real Zinc: 10 of 11 cases rebuild correctly.

Not shown: F-bounded entities and Metals.

### `core` and everything below it build and run on Scala 3

`probes/core3` compiles all of `core` with 3.9.0, through every phase: 417 Scala and 169 Java files, from the repo's own sources. 2.13 still builds the same sources. No `scala-reflect` is on the class path when it runs; cross-version reflection (`optimus.reflect`) takes its place. This is the first run of that module, the ported macros, the plugin and the loom agent together.

- All 13 modules below `core` compile on Scala 3 too, so nothing on the class path is Scala built by 2.13. They needed edits in 11 files, mostly result types on implicits.
- The unchanged `SimpleCalcs` entity gives the same 25 results on an all-2.13 and an all-Scala 3 stack.
- `Tour.scala` adds async collections, error recovery, `TypeInfo`, pickling and reflection: 33 of 33 results match.
- `core` needed small source changes in 16 files, all of which 2.13 accepts. One renames `StorageKind.Val`, which `dal_client` also uses; the file there cannot be compiled from the public export, so its half of the rename is unchecked. Its macros have Scala 3 versions. Five files that only implement 2.13 macros are left out or replaced, including PriQL's reifier, which `probes/priql` covers.

Some problems appear only after typechecking, so a typecheck is not enough to call a module ported:

- **Erasure differs.** 2.13 erases `Repr with Map[K, V]` to `Repr`'s bound, Scala 3 to `Map`. A call from Scala 3 code to the method built by 2.13 compiles, then fails when run. `LinkCheck.java` finds these by checking every reference in the class files; `core` had one such method, called from 29 places.
- **A class constant can break error handling.** `RTListStatic` named a `scala-reflect` exception with `classOf`. Without `scala-reflect`, the first node to fail broke all error recovery. It is now named by a string.
- **Overriding and erased signatures** are checked later: three classes failed there.
- **javac rejects one class file.** Scala 3 writes an undeclared type variable into the signature of a method that takes a value class with a wildcard argument, `G[_]`. 3.10.1 does the same.

Not shown: distribution, and OBT's own tests.

### The dal, platform and profiler modules build on Scala 3, and entities survive the DAL

`probes/platform-full` takes all eight modules (129,000 lines) through every Scala 3 phase with `-Ycheck:all`. The public export lacks libraries and generated classes that they use, so code that 2.13 can't compile is cut from both builds: 9,776 lines, mostly protobuf conversions in `dal_core`. That part is unmeasured.

- The rest needed edits in the repo's own files, which 2.13 also accepts. Macros, and the few classes that drive the Scala 2 compiler or REPL, have a definition in `scala-2.13/` and one in `scala-3/`. The probe's build script still replaces one call in one file for Scala 3.
- **Entities go to the DAL and come back the same.** The real resolver, picklers and serializers write entities and events to an in-memory server and read them again. What is stored is identical, and so are the queries sent, when references load, and lookups by key and index. `copyUnique`, `DAL.modify`, back references and tweakable functions also match: 112 of 112 results. Queries built by macros are barely covered: one index lookup and one rejected table scan.
- A stored entity's fields and methods have the names and types that 2.13 gives them, which the pickler depends on. The one difference is intended: a val inherited from a trait gets a real field, where 2.13 keeps it in a node.
- Of 208 property infos in the eight modules and `priql`, 206 have the same class and flags as on 2.13. The other two have types that depend on a parameter, for which the plugin uses the general class.

**Compiling was not enough here either.** Several plugin bugs passed every phase and all earlier tests, and only showed when an entity was written or read. The worst gave no error: the plugin did not pass on `@scenarioIndependent`, so about 100 nodes would have been cached once per scenario instead of once. The round trip saw it as two copies of one entity. Comparing the property infos of both builds then listed every case. It takes seconds and needs no tests, so it should run on every module.

**The loom agent skipped methods.** scalac removes code that can't be reached, such as what follows a call that returns `Nothing`. Scala 3 leaves it in. The loom compiler rejected it, printed a message and left the method unoptimised. It now drops such code first.

### Loom nodes compiled by Scala 3 run

`probes/loom` runs the same nodes compiled by 2.13 with the real plugin, and by Scala 3 with hand-written metadata, under the real agent and a 2.13-built `core`. All 14 results match. Nodes are cached, run concurrently, and are reordered by the loom compiler in both.

The agent on this branch has the changes this needs: skip the forwarders Scala 3 adds for inherited trait nodes, which otherwise create a second node; follow boxing bridges to the lambda they wrap; accept both lambda naming schemes; and handle function types that aren't serializable.

`run-gaps.sh` adds tweaks, `@async`, lambda serialization and virtual threads, all the same as 2.13. It also showed that by-name tweaks and tweak handlers failed in loom mode on 2.13 too; both are fixed here. Loom mode on 2.13 also accepted tweak handlers of the wrong type, which then failed with `NoSuchMethodError`. Both plugins now report them (`TweakHandlerTypesTest`). Loom needs `Seq[Tweak]` exactly, so a handler that returns `List[Tweak]` works without loom and has to change first.

Not shown: the site's own virtual thread helper script, which this repo lacks.

### The tools need work before a monorepo depends on them

**Repeatable output.** `probes/determinism` compiles the same files in different orders, and one at a time against the rest. File order changed nothing on either compiler. Compiling one file alone changed the TASTy of 4 of 23 classes on 3.9.0, and none on 2.13. The instructions were the same, but each class file holds an ID derived from its TASTy, so the class files differ too. A build cache keyed on content would then rebuild everything downstream.

The cause is that the TASTy writer shares equal types only when they are the same object ([scala/scala3 issue 26551](https://github.com/scala/scala3/issues/26551), open). Existing fixes in the fork cover this and related cases:

| Problem | Fix | State |
|---|---|---|
| TASTy differs between joint and separate compilation | [retronym/scala3 PR 29](https://github.com/retronym/scala3/pull/29) | Fork only |
| Positions of annotations from another file | [scala/scala3 PR 27359](https://github.com/scala/scala3/pull/27359) | Open upstream |
| Order of wildcard export forwarders | [retronym/scala3 PR 108](https://github.com/retronym/scala3/pull/108) | Fork, in progress |
| `NoInits` flag differs when read from TASTy | [retronym/scala3 PR 10](https://github.com/retronym/scala3/pull/10) | Fork, draft |
| Output depends on which phases are fused | [retronym/scala3 PR 37](https://github.com/retronym/scala3/pull/37) | Fork only |

**Incremental compilation.** Not safe to rely on yet. `probes/zinc` makes 72 small edits and compares each incremental build with a clean one. On 3.10.1 with Zinc 1.13.1, 16 gave a wrong result, some of them crashes at run time. Three of those also fail on 2.13. Of 30 scripted tests already marked pending in the fork, 29 fail as well.

| Gap | State |
|---|---|
| Constants, macros and transparent expansions in inline bodies, including the shape `Logger` has | Fixed in the nightly by [scala/scala3 PR 27895](https://github.com/scala/scala3/pull/27895), not released |
| Member types in a refinement, which `new { }` query rows have; fine on 2.13 | No report found |
| Companion `apply` added or removed; extractor result types; enum order; duplicate top-level names | Open upstream issues, no fix |
| Definitions added to package objects, at top level or through exports; annotation constructors; new initialisers | Fixes written in the fork |
| Macros that read the fields of a field's type, or have helpers in another module | Also on 2.13 |
| A private node that loses `@node` while an inline method calls it | Ours: the plugin has to put this in the API |

`dashboard/gaps.json` has the full list with workarounds.

**OBT.** Its cache keys downstream modules on the compiler's early output. On Scala 3 that output holds method bodies and positions, so editing a body or a comment changes the key (`probes/zinc/early.sh`); on 2.13 it doesn't. This comes from reading OBT's code, which was not run. Scala 3 also has no `-Ymacro-classpath`: with only early output visible, every case that used a macro from an upstream module failed, so those modules need the full class jars.

**IDE support.** IntelliJ does not run compiler plugins, so members added to entities need an IDE extension for Scala 3 as they do for 2.13. Where the IDE handles a language feature badly, limiting its use may be right permanently. [LANGUAGE.md](LANGUAGE.md) proposes which.

### Runtime reflection must go first

`scala-reflect` 2.13 fails on first use when the standard library is from Scala 3.8 or later, even for classes compiled by 2.13. The migration guide warns of this too. On the older library it runs, but gives wrong answers about classes compiled by Scala 3: `Option[Int]` reads as `Option[Object]` and case classes are not recognised.

`core` uses it for `PropertyInfo` types, the pickler registry, embeddables and versioning shapes. The replacement is metadata generated at compile time, which can ship on 2.13. The guide suggests `ClassTag`, Java reflection or `izumi-reflect`. In `probes/reflect`, `izumi-reflect` printed the same names on both compilers for all 11 types tried, but its hash codes differed for nested types, so hashes must not be stored or sent.

Some names derived from reflection are stored or sent: embeddable tags, registered field types, entity names in DAL messages, and PriQL's protobuf. An obvious port changes some of them (`Leaf` becomes `Leaf$`).

Compile-time metadata covers code that names its type, such as `f[T: TypeTag]`. Much of the code doesn't: it starts from a runtime `Class`, a value or a class name. Of the 44 files here that use runtime reflection outside macros and tests, about 30 do this.

| What it starts from | Examples | Replacement |
|---|---|---|
| The class of an entity, event or embeddable | Pickler lookup, `EmbeddableCompanionBase.fromArray`, `TypeInfoRuntime.shapeOf`, `MetaDataClassInfo` | The entity plugin writes a type descriptor into the class file on both compilers, found from the class at run time |
| A singleton or companion, by class or name | `JacksonSingletonSupport`, `EnumDeserializer`, `EnumOptionHandlers`, `RuntimeMirror.moduleByName` | Read the static `MODULE$` field. Objects nested in a class or trait have none and need another route |
| The members of a sealed family | `Enum.values`, `ClassInfo.directChildren` | Generate the list at compile time, in source order |
| Any other class | `ClassInfo`, `ReflectionUtils.reflectValue`, `TypeInfo.propertyParameterizedTypes` | Java reflection where erased types are enough. Otherwise a descriptor that the class opts in to |

`probes/reflect/run-dynamic.sh` runs these operations on classes from both compilers. With `scala-reflect` on the older library, several give a wrong answer for Scala 3 classes instead of failing:

- `primaryConstructor` returns the secondary constructor of a class that has one. `fromArray` uses it to rebuild embeddables.
- `Enum.values` comes back in a different order, with `Mon$` for `Mon`.
- Sealed children and Scala annotations come back empty. The DAL schema code reads `@key` and `@indexed` this way.

Java reflection gave the same answers on both compilers for every case tried, including the field lookup in `spray_json`'s `jsonFormat`.

Jackson's Scala module uses Java reflection too, but two things change. Version 2.17.2 can't write an `Enumeration` value on the Scala 3 library, even from 2.13 classes, because a private field was renamed; 2.23.1 can. Writing a bare case object gives `{}` on 2.13 and an error on Scala 3, with either version.

**Cross-version reflection takes `scala-reflect` out of the way.** The module `optimus.platform.reflect` is source-compatible with the part of `scala-reflect` that Optimus uses, about 65 operations. On 2.13 it is `scala-reflect` under another name, so types from the two are interchangeable; on Scala 3 it reads TASTy, through `tasty-query`, and pickles. Every module imports it on both compilers, except files that only 2.13 compiles. On 2.13 that changed no signature, and in the bytecode only where the reflection universe is fetched from, so code compiled earlier still links. `probes/reflect-facade` compares the two sides. The four DAL schema files that hold `ClassInfo` compile against it once two lines that Scala 3 rejects for other reasons are changed.

- 345 of 349 answers about the test classes match 2.13. Three of the four that differ are a type parameter's name in one label and a refinement type shown as its first parent. The fourth is the set of `Product` methods on a case class.
- Of 333 answers from operations the schema code doesn't use, such as `baseType`, `reflectMethod` and `asSeenFrom`, 312 match. Most of the rest are aliases that Scala 3 resolves before they reach `optimus.reflect`, parents added by the 3.9 library, and specialised classes.
- For the 2,747 classes of `core`, built by 2.13, 2,646 give the same list of members as `scala-reflect`. The other 101 all have a known cause:
  - 35 are classes the compiler made, with no Scala signature. `optimus.reflect` can't list their members and says so. This is its only real gap here.
  - In at least 42, `scala-reflect` has the odd answer: it lists Java bridge methods, omits Java constructors that aren't public, or misnames inner classes.
  - 3 fail only in `scala-reflect`. The rest are printed names and a parent added by the 3.9 library.
- `core` built by Scala 3 runs on `optimus.reflect`, in `probes/core3`.
- Starting takes about half a second, as with `scala-reflect`. Reading all of `core` adds about 110 MB of heap, against 40 MB.
- Field order is lost for classes built by 2.13, because `tasty-query` keeps their members in a hash map. Classes built by Scala 3 keep it.
- `tasty-query` 1.9.0 is documented as thread-safe, but a class loaded by another thread at the wrong moment is reported missing: 72 of 1,204 rounds in a stress test, and 0 of 1,188 with a three-line fix. The fix is proposed upstream in [scalacenter/tasty-query PR 484](https://github.com/scalacenter/tasty-query/pull/484). Until a release has it, `optimus.reflect` runs one query at a time, under a lock that all mirrors share, as `scala-reflect` does. In `probes/reflect-facade/run-shim-race.sh`, eight threads got wrong answers in 28 of 114 rounds without the lock and in none of 63 with it. The lock costs nothing on one thread, but eight threads read all of `core` in 0.9 s, where they took 0.5 s without it.

The DAL schema (`ClassInfo`) and the shapes registered for versioning (`TypeInfoRuntime`) find an entity's fields by annotations that the entity plugin adds, `@stored` and `@valAccessor`. Without them Scala 3 gave every entity an empty shape and a schema with only its keys, and no error. The Scala 3 plugin adds them now, and `probes/platform-full` compares both on the two compilers.

`tasty-query` has to match the compiler's minor version: 1.9 for 3.9, 1.10 for 3.10. Still missing: members of compiler-made classes, and class loaders that don't list their URLs. `ToolBox` is out of scope.

**The compiler itself could stand behind `optimus.reflect`, but `tasty-query` is the better backend.** On 2.13, `scala-reflect` is the compiler's own symbol table with locks around it, and the same works on Scala 3. `probes/reflect-dotc` has `optimus.reflect` on the 3.9.0 compiler, with the same public API, and passes the same tests.

| | tasty-query | compiler |
|---|---|---|
| Schema answers unlike 2.13, classes built by Scala 3 | 4 of 349 | 4 of 349 |
| Schema answers unlike 2.13, classes built by 2.13 | 11 of 349 | 22 of 349 |
| Other answers unlike 2.13 | 21 of 333 | 34 of 333 |
| Reading 400 more classes, built by 2.13 or by Scala 3 | 1.3 s, 1.4 s | 2.4 s, 2.6 s |
| Heap and metaspace, classes built by Scala 3 | 105 + 12 MB | 84 + 30 MB |
| Jars at run time | 2 MB | 25 MB |

- For the compiler: it has all the information that Scala 3 has about a type, needs no second reader of TASTy, and keeps the field order of classes built by 2.13.
- Against it: each query depends on one compiler run that never ends. The compiler reports a class it can't read once, and answers later questions about it wrongly without an error. Without a lock it is unusable from several threads. The port uses 271 internal methods and fields. It compiles unchanged on 3.8.0 and 3.10.0, but not on 3.10.2-RC3.
- 19 of the 22 differences for 2.13 classes are one bug of 3.9.0, which fails on some annotation arguments. It is fixed in 3.10.2-RC1; the fix wasn't tried here. The compiler also leaves out private members of Java classes.

The port stays useful as a second opinion on `tasty-query`, and as a fallback if that library is abandoned.

What blocks the Scala 3 build is code that names `scala-reflect` directly. Once that code imports `optimus.reflect`, compile-time descriptors can follow one at a time. Stored types and picklers use them already; for other code `optimus.reflect` can stay.

Three things to know when moving code:

- Code in a file with `package optimus` as its own clause, or that imports `optimus._`, can no longer write `reflect.ClassTag` for `scala.reflect.ClassTag`. It fails to compile. Nothing here does this.
- A type tag names an inherited type through the object it belongs to, as 2.13 does, so `picklerOf[Day.Day]` finds the enumeration `Day`. Inside a local class it names the class that declares the type instead.
- `currentMirror` uses the class loader of its caller on both compilers. On Scala 3 a type tag still uses `optimus.reflect`'s loader, so with nested class loaders `optimus.reflect` must be in the same one as the classes it describes, or a child of it.

The files here that use runtime reflection, apart from tests:

| State | Files |
|---|---|
| Compiles on both | Every file outside the `scala-2.13/` folders. `ReflectUtils` and the universe behind `TypeInfoRuntime` have a version for each compiler. Not every path was run |
| Small gap | `GraphConsole` needs a few more operations |
| Not possible | `RuntimeExecutor`, `ScalaCompilerUtils` and `ScalaToolboxManager` compile code with `ToolBox` |

### `priql` builds on Scala 3 and gives the same answers

`probes/priql3` compiles all of `priql`, 170 files, from the repo's sources on top of the Scala 3 `core`, using the prototype entity plugin. Every class links. The query macros are ported onto the real `Query`; 2.13 still builds the same sources, with small edits in 11 files.

- 126 queries run on both builds and give the same results, 34 of them on pivot tables. Three throw, with the same exception on both.
- 122 query trees are identical. Three differ because Scala 3 desugars `for` differently. The fourth uses a string interpolator: on 2.13, asking for its tree throws `NoClassDefFoundError: scala/<repeated>`. In-memory queries never ask, but a DAL query would. Scala 3 reifies it.
- Pivot rows have members that depend on the data's column names. On Scala 3 the macro returns a refinement of `PivotRow`, which reads them by name. Rows built with `new { val year = ... }` in user code lose their members, and need a trait or an explicit type. Entities as a pivot source, and sending pivot rows between processes, are untested.
- Most query methods became one-line `inline` definitions, where only the lambda goes through a macro. `map`, `on` and the default aggregation rules still need macros of their own.
- **Equality on anonymous rows needs compiler internals.** The 2.13 macro adds `equals` and `hashCode` to a user's `new { }` row. The Scala 3 macro API can only add members to classes the macro itself creates.
- **`priql` needs the entity plugin to compile.** Its classes implement abstract nodes. This found a bug in the prototype, now fixed: a node that implements a method without `override`.
- **The first real use of `optimus.reflect` exposed an error that no test had shown.** `isAbstract` was false for every method, which broke every generated proxy class. `optimus.reflect`'s test now compares the flags of 27,680 classes and members of `core`: 98% match, and none differ on `isAbstract`.

- **Queries that call nodes run concurrently, as on 2.13.** A second test has 15 queries whose lambdas call nodes. A small plugin phase after inlining picks the node version of the query method. The same lambdas become nodes on both compilers, rows run at the same time, and the results match.
- **The agent can skip a class without stopping the program.** The prototype plugin made no counterparts for `@async` methods, so the agent logged an error for each class with one and left it untransformed. The plugin is fixed, and the test scripts now fail on that message. Production should too.

Not covered: running queries on a real DAL, and compiling source text at run time.

### PriQL can keep its runtime model

A query macro keeps the compiled function and also builds a tree of `RelationElement`s from the lambda's source, which binders translate for the DAL. `probes/priql` compiles one unchanged query file on both compilers. The 2.13 side uses the repo's own reifier; the Scala 3 side is 323 lines of quotes. Of 61 queries, 58 produce the same tree and all 61 the same result.

- The three differences come from how `for` is desugared. In one, `for (t <- q; n = ...) yield`, 2.13 reifies the query and Scala 3 does not.
- A macro on 2.13 and an `inline` method on 3 can share a name with ordinary overloads, so user code does not change.
- Eight of 19 whitebox macros need the more precise type they return, and become `transparent inline`. [WHITEBOX.md](WHITEBOX.md) lists them, and what replaces whitebox macros in libraries.
- `new { }` rows work unchanged if `map` is a transparent inline method, at the cost of an implicit that allows structural selection wherever `optimus.platform._` is imported. A named `Row` parent is cleaner for new code.
- **Reification failures give no error.** The filter moves to the client, so a Scala 3 gap shows up as a slow query, not a compile error.

`probes/data` shows the SQL that the binder for projected queries makes, with `@reified` methods. Not shown: a real DAL.

### The example programs and the talk run

`probes/examples` compiles `examples_platform` and the talk's build tool with both compilers, runs 49 programs, in 46 runs on each build, against an in-memory DAL, and compares what they print. This is the closest thing here to user code. All 46 runs print the same; three of them stop with the same error on both. All 125 property infos match, and no reference fails to link.

- Two files needed an edit that 2.13 accepts. The `new { }` rows in queries got named types in a patch that only Scala 3 uses; 2.13 accepts it too.
- **`DelayedInit` has no effect on Scala 3, and there is no warning.** `LegacyOptimusApp` depends on it, so the body of such an app would run before its command line is parsed. 34 of the 49 programs are such apps. A small plugin phase restores it; rewriting to `OptimusApp` with `run()` is better.
- **`Query.display` lost its columns.** Its implicit is a contravariant type class, and on Scala 3 the row type is inferred as `Any`, without a warning. Two more instances fix it with no change for callers. [TABULATOR.md](TABULATOR.md) has the cause and the options.
- **Case class rows gained `_1`, `_2` columns.** Scala 3 gives case classes these public methods, and `TypeInfo` took them for properties. It now leaves them out. `probes/display` tests both fixes on both compilers.
- `DAL.modify(x)(price = 5)` on a `Double`, and queries over an abstract row type, needed fixes in the ported macros.
- An app that is the companion of its arguments class does not compile while `OptimusApp` has an implicit `manifest` member. It no longer has one.

Not shown: `reactive` is missing from the export, so the talk runs on a small stand-in. The Optconf and PGO tools need input files and are only compiled.

### Scala 3 is about as fast as 2.13 in loom mode

`probes/perf` times the same cases built by 2.13 with state machines, by 2.13 in loom mode, and by Scala 3. For code that uses the graph, Scala 3 is within 6% of 2.13 in loom mode. Loom is over 100 times faster than state machines for plain `@async` calls, twice as fast for a sequential fold, 18% slower for deep recursion through new nodes, and 10% slower when waiting for batched requests. Code that builds many small tuples is 23% slower on 3.9.0, which boxes their elements; [scala/scala3 PR 27927](https://github.com/scala/scala3/pull/27927) fixes that and is unreleased. [HANDOVER.md](HANDOVER.md) has the numbers and their limits.

### Some code compiles and behaves differently

`probes/behaviour` runs one source file on both compilers. Hash codes, hash iteration order, initialization order and class names match. These differ:

- `List(i, d)` and `if (c) i else d` keep the `Int`, so `1.0` becomes `1` and a different overload can be chosen. `-Wnumeric-widen` reports each case.
- A contravariant implicit resolves to the most specific instance instead of the most general. `-Xsource:3-cross` gives 2.13 the new behaviour. It does not cover the type that Scala 3 infers for such an implicit's own type parameter, which can become `Any`.
- An implicit that 2.13 rejects can fit on Scala 3, when a type parameter occurs in its own bound. If it is as specific as the one that 2.13 uses, the one without implicit parameters is preferred. Mapping a sorted map with `.apar` to keys that have no `Ordering` therefore returns a `Map` instead of an `Iterable`. [SORTEDMAP.md](SORTEDMAP.md) has the analysis.
- Arithmetic can be done in another type. Passed to an overloaded method whose overloads all take a `Double` there, `7 / 2` is 3.5 on 2.13 and 3.0 on Scala 3. Where a `java.lang.Long` is expected, 2.13 calculates in `Int` and Scala 3 in `Long`. No compiler warns.
- At `-source:3.9`, `for { x <- xs; y = f(x) }` runs the body right after each `f(x)`. 2.13 and `-source:3.0-migration` call `f` for every element first.
- At `-source:3.9`, a case class with a private constructor has a private `apply`, so a call can use another `apply` of the companion.
- Computed `serialVersionUID`s, and the field names in Java-serialized data. See below.
- Names of lambdas and lazy val fields, and the order of declared fields.
- An alias such as `type projected = _projected @getter` no longer puts its annotation on the getter. On Scala 3, `@getter` works only where it is written out, so reflection does not return the annotation. The Scala 3 plugin handles the aliases of Optimus; aliases in user code need the lint.

Running 2.13 classes on the 3.9 library changed nothing, so these come from the compiler.

### Java-serialized data mostly can't cross between the builds

`probes/exchange` writes values with one build and reads them with the other.

- **27 of 54 values survive both ways.** Queries sent as relation trees are identical byte for byte. Collections with their own serialized form are fine. Entities, embeddables, `TypeInfo`, property infos, tweaks and lambdas fail.
- **Most failures are loud**: the computed `serialVersionUID` differs, for 3,000 of the 4,600 serializable classes here, and for `Left`, `Success`, `BigDecimal` and `FiniteDuration` in the library.
- **Declaring the ID is not enough.** 2.13 renames a private field that a companion or inner class uses; Scala 3 keeps its name. With equal IDs the field deserializes to zero or null, with no error. `private[pkg]` keeps the name on both. `TreeMap`, `TreeSet` and `1L to 3L` have this fault in the library, so no change here can fix them.
- **A reader that ignores the IDs** recovers all but these cases and lambdas.

So all processes that exchange Java-serialized objects have to run the same build. That covers distribution and any stored Java-serialized data. DAL data is not affected: it goes through the picklers.

Swapping jars also fails: 2.13-built modules miss 276 members of the Scala 3 builds, and 411 the other way. A module has to run on the build it was compiled against, which building every shared module twice ensures.

### Most of the errors come from a few macros

Errors when typechecking each module on Scala 3 in migration mode, against dependencies built with 2.13. "After fixes" adds Scala 3 versions of two macros, `Logger` and `SourceLocation` (about 120 lines, `core_macro/src/main/scala-3` and `breadcrumbs/src/main/scala-3`). For `core` and `priql` it also corrects one alias in `scala_compat`. For `core` it includes everything in `probes/core3`; with only the two macros and the alias it was 221. The last column is after the full port.

| Module | Lines | Errors | After fixes | Ported |
|---|---:|---:|---:|---:|
| annotations | 260 | 0 | | 0 |
| collections | 3,472 | 0 | | 0 |
| scala_compat | 1,907 | 33 | | 0 |
| core_macro | 1,008 | 36 | | 0 |
| spray_json | 3,401 | 101 | | 0 |
| utils | 6,959 | 48 | 41 | 0 |
| breadcrumbs | 6,308 | 76 | 8 | 0 |
| instrumentation | 7,710 | 147 | 8 | 0 |
| core | 76,517 | 621 | 0 | 0 |
| priql | 34,000 | 742 | 330 | 0 |

- Of `core`'s 221, 179 were in files that define macros or use reflection.
- Of `priql`'s 330, 37 are ordinary source errors. The rest are calls to Scala 2 macros, macro-supplied implicits, or files full of macros, which may hide more.
- The alias is `IterableLike` in `scala_compat`, which passes `Any` where a type constructor is expected. It breaks `.apar` and `.aseq`, used in 154 files. `type AnyK[X] = Any` in its place compiles on both.
- `dal_core` and everything above it need generated and internal sources that the public export lacks. `probes/platform-full` cuts what depends on them.

`priql`'s 742 is from the first build in `probes/priql3`, on the Scala 3 `core`. The first two counts stop at pickling, so later phases can add errors. The ported modules go through every phase. Nothing here measures changes in behaviour that give no error.

### Source incompatibilities users will meet

- **`given` is a keyword.** `given(tweaks) { ... }` is core Optimus API. `` `given` `` compiles on both; an alias would read better. This repo has about 73 uses in 29 files.
- **`f _` on a by-name parameter** is an error under `-Xsource:3` and Scala 3. 105 uses in `core`. Check that `() => f` keeps the behaviour the graph relies on before rewriting.
- `{ x: T => ... }` needs parentheses, `do ... while` is gone. Both are mechanical.
- Implicit definitions need result types, or they can fail to resolve in the same file (most of `spray_json`).
- Calls that omit `()` stop compiling when an overload takes a parameter (`JsValue.toString`).
- `val (a: T, b) = pair` and `for ((a: T, b) <- xs)` are errors when the pattern can fail. Under `-source:3.4-migration` the loop compiles and throws `MatchError`, where 2.13 skips the element. Writing `case` in the generator keeps the skipping and works on both compilers.
- `new { val p = 1 }` loses its members from the inferred type, which affects `map(x => new { ... })` in queries. An explicit refinement type works.
- An override without a result type takes the parent's type, not the type of its body. For a node, that also changes its property info. `-Xsource:3-cross` gives 2.13 the same rule.
- Private type parameter names can clash with inherited ones, and wildcard-import precedence differs (`@loom` in `CoreAPI`).

### Existing bugs found on the way

The loom compiler in the entity agent could write a local variable with a negative range, and the JVM then rejects the class. `MyFinanceUtils`, built by 2.13, failed to load. Fixed here.

DONE on 2.13: the files that describe entities now hold the same on both compilers, also after an incremental compile. Before, the plugin crashed on a trait that declares a field with personal data and on a field whose type is an alias of such a type. Some field names had an internal suffix, such as `home$impl.city` or `name$backing`. An incremental compile dropped what `@meta` gives a package or a subclass, and removing the source of one left its entry behind. Anything that compares field names from these files with stored ones sees the corrected names after the next compile. `probes/metadata` tests each case; OBT's own incremental compile was not run.

A projected query on a field inside an embeddable, such as `_.home.city.name`, throws a `ClassCastException` in the binder unless the entity declares a `@projected def` for that path. It does so on both compilers.

`TypeInfo.structuredPropertyNamesFilter` compares an ASM `Type` with the int constant `Type.VOID`, so the check is always true and void methods are not filtered. Scala 3 rejects the comparison. `Type.VOID_TYPE` looks like the intent.

## Phases

[LOOP.md](LOOP.md) proposes how agents could run phases 1, 6 and 7 over the monorepo. DONE: the driver, its guard and the agent instructions, tried on two modules of the buildtool. TODO: a module with entities and queries, and a run in which the driver starts the agents itself.

### 0. Drop 2.12: DONE here

Frees the version folders and the `@staged` machinery for 2.13 and 3.

- DONE: `scala-2.12/` is gone (36 files, 4,687 lines). So are the 2.12 branches in the plugins, `core` and `priql`, and the 2.13 migration checks that only ran on 2.12.
- DONE: files that Scala 3 compiles unchanged are in the main folders, so `scala-2.13/` holds only what is for 2.13: macros, and code that drives scalac.
- The rewriter in `stagingplugin` still has its 2.12 rules. Remove those when it gets rules for Scala 3.
- `optimus.scalacompat` and `scala212.DefaultSeq` stay as they are: user code depends on them, so removing them is separate work.

### 1. Lints and common subset, on 2.13: STARTED

Remove problem constructs before any Scala 3 build exists. [LINTS.md](LINTS.md) lists each construct, what finds it and the rewrite. The priority is code that compiles on both versions but behaves differently, since that was the expensive tail of the move to 2.13.

- Ban new uses first, so the backlog only shrinks: `scala-reflect`, macro definitions, dependence on generated names.
- Turn on `-Wnumeric-widen`.

- Turn on `-Xsource:3-cross` per module, with migration warnings as errors once clean. It also applies Scala 3's rules on 2.13 for implicit resolution and inferred override types, which leaves fewer differences in behaviour. It changes some class files (case companions stop extending `FunctionN`), so check Java callers.
- `collections` typechecks cleanly but has one error in a later phase: a class overrides a `var` from a trait. Expect more of these in other modules.
- Compile shared code on Scala 3 under its default rules, not a migration mode, so nothing depends on transitional behaviour.
- Use scalac's own quick fixes first. Extend `RewriteComponent` for what they miss.
- Fix the `IterableLike` family in `scala_compat`.
- Decide the `given` spelling.

### 2. Replace runtime reflection, on 2.13: STARTED

- DONE: today's stored and transmitted names are recorded as golden files. The tests have not run under OBT.
- Take an inventory in the monorepo, by running tests and applications with `-Doptimus.monitor.scalaReflection=<directory>`. The entity agent then counts every call to `scala-reflect` in the classes that are loaded, libraries included, and each process writes a CSV file on exit. Calls whose type is known at compile time are listed apart, because a descriptor can replace them. Three limits:
  - A process that is killed writes nothing. Sending the counts as breadcrumbs from `core` would cover those.
  - Calls count against the method that makes them, so uses through a helper show under the helper.
  - `RuntimeMirror.moduleByName` tries Java reflection first, and only its fallback counts.
- Introduce one compile-time type descriptor and move `PropertyInfo`, picklers, embeddables and versioning shapes to it. [DESCRIPTORS.md](DESCRIPTORS.md) has the design and four steps. DONE: all four, except the schema's field lists. Pickler lookup and registered field types use descriptors, a macro writes one where code names a type, and both plugins record each stored class. Picklers and versioning shapes read that record, so entities, events and embeddables are stored and read without reflection. Classes compiled before the plugins wrote records still use it. TODO: decide whether to move the schema's field lists, which would change their order.
- DONE: make the descriptor reachable from a runtime `Class`, for stored entities, events and embeddables, through an annotation in the class file.
- Change the user-facing APIs that expose reflection types: `CustomPicklingSpec.pickler` and `Enum[T: TypeTag]`.
- DONE: cross-version reflection is a module, every module here uses it on both compilers, and it is safe to use from several threads.
- Move the monorepo's imports to `optimus.reflect`. Lint 20404 finds them.
- Upgrade Jackson, and compare its JSON output on both compilers.
- Delete the unused ToolBox paths. The REPL can stay on 2.13 for longer.

### 3. Build: compiler fixes STARTED, OBT TODO

- OBT builds a module for both versions, with `scala-2.13/` and `scala-3/` folders and an allowlist of modules that must pass on 3.
- Every shared module is built twice. 2.13 can read Scala 3 output only up to 3.7, so a 2.13 module cannot depend on a 3.9 one.
- Key downstream modules on Zinc's API hashes instead of early output. Without this, pipelining gives no caching benefit.
- Take the first compiler release with scala3 PR 27895 as the minimum version, and upstream the incremental fixes already written.
- Use the Scala 3 Zinc bridge: `ScalacProvider` names the Scala 2 one.
- Fix or work around the repeatability and incremental compilation gaps before relying on cached Scala 3 output. Until TASTy is stable, a cache key could ignore the TASTy ID.
- Compare incremental output with a clean build after random edits, in CI, for both compilers.
- Each version gets its own third-party classpath. Audit libraries without a `_3` artifact; `kafka` core is one.

### 4. Macros: STARTED

151 definitions in 29 files. Keep the signature the same in both version folders and put only the implementation behind the split.

Every macro is ported except `Splicer`, which only other 2.13 macros use. `recover` accepts the same exceptions as on 2.13, with one gap: `-Xmacro-settings:rtException:<class>` adds an exception to the list on 2.13, but Scala 3 offers macro settings to experimental code only. Builds that use it have to list such exceptions in the source, or let them extend `RTExceptionTrait`.

Neither compiler parses the other's macro definitions, so a class can't hold both. Each class with macros extends a trait that both folders define, such as `QueryMacroMethods` for `Query`. Code that recognises a macro by the class that declares it has to look for the trait too: both PriQL reifiers do this to spot a query inside a lambda.

| Group | Definitions | Approach |
|---|---:|---|
| `Logger` | 30 | `inline def`. Prototype done |
| PriQL (`Query`, reified lambdas) | 39 in `Query`, more in pivot | See below. Ported onto the real `Query` |
| `TypeInfo` | 1 main | Quotes macro. In a prototype 56 of 64 cases match; the rest are the `new { }` rule, inferred common supertypes, and a 2.13 bug |
| Pipes and conditionals (`MiscUtils`) | 9 live | `inline def` with no quotes |
| Source positions | 3 | Small quotes macros. One prototyped |
| Copy-with (`applyDynamicNamed`) | 6 | Quotes macro |
| Others | remainder | Case by case |

PriQL:

- Implement the reifier with quotes: first normalise Scala 3 trees to the shapes scalac produces, then port the existing passes. Keep the runtime elements, binders and lambda compiler.
- Warn on both compilers when a query is not reified. Do this on 2.13 first, to get a baseline from the monorepo.
- Dump trees for a query corpus from both compilers and diff them. `QueryTreeComparer` ignores metadata, so it is not enough alone.
- Pick the node version of a query method in a plugin phase after inlining, as 2.13 does after the macro expands (`AutoAsyncComponent.scala:1886`). DONE, as part of `AutoAsync` in `probes/plugin`.
- Decide how `new { }` rows are supported.

### 5. Entity plugin for Scala 3, loom only: STARTED (probes)

DONE: `examples_platform/.../entities/SimpleCalcs.scala`, one entity with tweakable nodes, driven by a small `main`.

- API, before typer: `Entity` parent, companion, `apply`, property infos, `@node` function types.
- Code, after pickler: `$queued` and `$newNode` stubs, `@nodeLift` arguments and tweaks, val accessors, entity info.
- Late: `@loom` metadata from final names.
- DONE: keys, indexes, events, embeddables, stored vals that load on demand, and the field layout that the pickler expects.
- DONE: entities nested in classes, and tweak handlers with their checks.
- DONE: entity objects that are also companions, and node vals in entity objects.
- DONE: child-to-parent properties, read from either side in `probes/platform-full`.
- DONE: the part of `AutoAsync` that decides what runs in parallel, 240 lines instead of 2,159. 2.13 also inlines `Option`, `Either`, `foreach` and `Map.getOrElse` so that no closure blocks a thread, which loom mode doesn't need. Its warnings stay with the 2.13 build while that compiles the same sources, and have to be ported before 2.13 goes.
- DONE: `@loomOff` is an error.
- DONE: loom metadata for lambdas that the compiler moves to an outer class.
- DONE: default arguments that call nodes are nodes themselves. Without that, scenario-independent code could take a tweakable value through a default argument with no warning.
- DONE: the files that describe a module's entities hold the schema version, the fields with personal data, and the owners and catalogues that `@meta` gives. `probes/metadata` compares them with 2.13's, entry by entry.
- DONE: `@withLocationTag`. `ScenarioMap()` in an entity compiled, and then threw "needs to be compiled with optimus plugin".
- DONE: a search for more of that kind. `probes/calls` calls each method that only works when the plugin replaces the call, and looks in the class files of both builds for calls that were left.
- DONE: projected queries. The plugin did not tell the DAL which fields have columns, so such queries fell back to scanning the table. `@reified` methods are replaced by their bodies in queries.
- DONE: `monoTemporal`, `fullTextSearch` and `slotNumber` are recorded for the store. Before, a mono-temporal entity would have been stored as a bitemporal one, with no error.
- DONE: equality of `@embeddable` and `@stable` classes, which are cache keys. With the compiler's own `equals`, two values that hold `NaN` differ, so a node would run again for each. Hash codes equal 2.13's, and embeddables with `@node` constructors are interned.
- DONE: `@impure` methods fail at run time when a node reaches them through a method that isn't marked. `@async @givenAnyRuntimeEnv lazy val` runs once and frees its captured scenario.
- DONE: by-name tweaks. `Tweaks.byName(a := b)` has to keep `b` as code, or a tweak that is used in a later scenario gets an old value, with no error.
- DONE: the checks that stop wrong results, and those on keys, indexes, embeddables and object initialisers. Both plugins take their messages and numbers from the same `alarms` sources. `probes/checks` holds 208 small programs, a few of them correct; both compilers give the same number, or none, for 205. The platform, `priql` and the examples compile without a false error. In the platform modules the ported warnings appear at the same lines as on 2.13, and at one more, where a scenario-independent node does call an `@async` method that isn't.
- The three other programs: Scala 3 reports a `def` that overrides a `val` itself, and `return` and reserved parameter names in nodes just work, because loom generates no class per node. User code can't use either while 2.13 compiles it.
- DONE: `@backed` properties. A tweaked value is stored with the entity and read back, also for a def of a trait and for one that a subclass overrides. The rules for `@backed` give the same errors on the same lines.
- DONE: vals of stored traits. A `@node val` of a trait failed when it was first read. A `private val` of a trait was not stored, with no error. Both now match 2.13, including two traits with a private val of the same name.
- TODO, a lint: on both compilers, an entity that extends two stored traits with a `private val` of the same name stores only one of the values, under that name. The other val reads back with the wrong value, with no error.
- Not ported: failures inside the 2.13 plugin's own phases, which don't apply; coding standards and API rules (`CodingStandards`, `GeneralAPICheck`, `OAPICheck`), which can become lint rules. While 2.13 compiles the same sources it reports these.
- Not ported: the 2.12 rewriter and position validator.

Loom mode on 2.13 already skips the warnings for sync code calling async code (`AsyncGraphComponent.scala:652`). Decide whether Scala 3 restores them.

### 6. Modules, in dependency order: STARTED (probe)

DONE: `priql`, `core` and the 13 modules below it compile and run on Scala 3, in `probes/core3` and `probes/priql3`.

- DONE: the dal, platform and profiler modules, in `probes/platform-full`, except what needs sources that the public export lacks.
- DONE: `examples_platform` and the talk, in `probes/examples`.
- DONE: `Query.display` infers its row type on Scala 3, as described in [TABULATOR.md](TABULATOR.md).
- DONE: `TypeInfo` leaves out the `_1`, `_2` methods of case classes.
- Next: that remainder, inside the monorepo.
- DONE: `InfoCheck` on every module. Two of 208 property infos differ, harmlessly.
- Separate code that runs in the compiler from code that runs in production. The staging plugin and the REPL sit in modules that production code depends on, and pull `scala-compiler` onto its class path. The alarm catalogue has no such dependency on Scala 3 any more, and gives the macros of both compilers their messages.
- DONE: every macro has a definition in `scala-2.13/` and one in `scala-3/`. Both compilers build all modules from the repo's own sources.

annotations, collections, scala_compat, core_macro, spray_json, utils, breadcrumbs, instrumentation, core, priql, then dal and platform.

### 7. Prove equivalence: TODO

- STARTED: diff what each compiler resolved: the implicit, the member and overload, and each conversion between numbers. `probes/implicits` reads Scala 3's from TASTy files and 2.13's from a compiler plugin. On the platform, the examples and the buildtool, 288,003 of 288,307 pairs are the same, and it groups the rest by pattern. Run it on each module of the monorepo as it is ported.
- Repeat that on the platform once it compiles with `-source:3.9`. At `-source:3.0-migration` an implicit in an inner scope does not take precedence yet, and there is no warning.
- STARTED: diff which calls became nodes in each class. `probes/calls` does this for the platform and the examples.
- Diff the relational trees that PriQL builds, on queries from the monorepo. `probes/priql3/run.sh` does this for 126.
- DONE: serialization between the two builds, in `probes/exchange`.
- Find every place in the monorepo that stores Java-serialized objects or sends them to a process that is deployed separately. Each must flip together, or change format.

### 8. User code, flip, de-cross: TODO

- Allow Scala 3 features one at a time, each once the IDE, debugger and incremental compiler handle it.

Scala 3-only syntax becomes available in shared code only after 2.13 is gone.

## Scala 3 features under the constraint

`probes/features` compiles a snippet of each on both compilers.

**Already usable in shared code.** On plain 2.13: `List[?]`, `f(using x)`. With `-Xsource:3-cross`: `import a.*`, `import a.{b as c}`, `f(xs*)`, `A & B`, `open`, `infix`.

**Not accepted by 2.13.18.** `def f(using ...)`, `given`, `extension`, `enum`, `export`, `opaque type`, top-level definitions, trait parameters, `new`-less creation, union types, type lambdas, context functions, `inline`, match types, `derives`, `then` and indentation.

Backport candidates for a private 2.13 build. Costs are estimates; none has been prototyped.

| Feature | Value here | Cost | View |
|---|---|---|---|
| `def f(using x: T)` | Call sites already work, so this completes the pair | Low: parser | Do it if we backport anything |
| Top-level definitions | Replaces 25 package objects here | Low to medium | Worth considering |
| `enum` | 1,133 `case object`s here, some of them enum-like | Medium to high: desugaring, plugin and pickling interaction | Largest modelling gain; prototype before deciding |
| `extension` | 142 implicit classes here | Medium: resolution rules differ, which risks drift | Not now |
| `opaque type` | 97 `AnyVal` classes here | High: typer and pickle format | Not now |
| `inline`, match types, unions, context functions | Low until 2.13 is gone | Very high | No |
| Indentation syntax | Style only | Medium | No |

A backport also has to be supported by IntelliJ's Scala plugin and by every tool that parses 2.13, which may cost more than the compiler change. A better first use of a private 2.13 build is diagnostics: warn where 2.13 resolves an implicit or infers a type that Scala 3 would treat differently.

## Decided

- The Scala 3 build is loom-only.
- 2.12 support is dropped first.

## Open decisions

1. Can runtime reflection be replaced on 2.13 before the Scala 3 build starts?
2. How should `given` be spelled in user code: backticks or an alias?
3. Is 3.9 the target? It is the current LTS and needs JDK 17. 3.3 keeps the 2.13 library but its support is planned to end in September 2027.
4. Is a private 2.13 build acceptable for language backports, or only for diagnostics?
5. Which Scala 3 features stay off limits after 2.13 is gone, for the sake of the IDE and build tools?
6. Do `new { }` query rows keep working unchanged, or move to a named `Row`? The examples needed named types.

## Future work

- The tree checker of 3.9.0 wrongly rejects a private class used from a nested anonymous class (`probes/core3/ycheck`). `core` has one, so the probe drops its `private` before compiling with `-Ycheck:all`.
- PriQL's compilation of code at runtime.
- The REPL on Scala 3.
- IDE support for members synthesized before typer.
