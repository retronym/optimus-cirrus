# The buildtool on 2.13 and Scala 3

The Optimus Build Tool, ported by following [PROCESS.md](PROCESS.md). It is the largest application in the public export, and it uses entities, zinc, coursier, jgit and JSON macros, so it is a better test of the migration than another library module would be. The counts are in [probes/obt/metrics.json](probes/obt/metrics.json).

## Status

| Module | Scala lines | 2.13 | Scala 3.9.0 | Tests, both compilers |
|---|---|---|---|---|
| `core` | 1,802 | compiles | compiles, no edits | covered through the other two |
| `format` | 14,057 | compiles | compiles | 2 of 2, identical results |
| `runconf` | 4,110 | compiles | compiles | 1 of 1, identical results |
| `app` and `rest` | 51,552 | compiles, 22 files with parts cut | compiles in a trial copy | none yet |
| `htmlreport` | none, 3,943 of Java | not built yet | not built yet | none |

`LinkCheck` finds no broken references in the Scala 3 class files, including those of the trial.

The edits for `app` that the lints asked for are committed. The rest exists as a trial, because `app` has no test yet that pins its behaviour, and the process wants that first.

## Silent changes

One so far. `NativeLibraries()` calls `apply(includes: FilePath*)` with no arguments. On 2.13 `includes` is `Nil`; on Scala 3 it is an empty `ArraySeq`. The two are equal, so nothing failed, but 72 of the 217 lines that the run configuration test records differed. Lint 20416 now reports such calls.

A second one was avoided. In `SandboxedInputsImpl` two `Ordering`s fit, and Scala 3 reports an ambiguity. The one chosen decides the order of a fingerprint, so picking the other would have changed cache keys without any error. The trial names the type for which only the ordering that 2.13 uses fits.

`app` has not run on Scala 3, so there may be more.

## What it took

| | `core`, `format`, `runconf` | `app`, `rest` |
|---|---|---|
| Files touched | 8 of 172 | 34 of 315 |
| Lines added, removed | 16, 23 | 139, 153 |
| Files in version folders | 0 | 0 |

That is about 0.25% of the lines. In `app`, two thirds of them have one cause: 41 uses of `A#A`, a projection on a type parameter, in the API of the artifact cache.

| Cause in `app` | Sites | Found on 2.13 by | Kind of edit |
|---|---|---|---|
| `A#A` on an abstract type | 41 | Lint 20418, written after this | Needs thought: one redesign of the type parameter, then mechanical |
| Lambda parameter with a type but no parentheses | 5 | `-Xsource:3` | Rewrite |
| `format (xs: _*)` | 4 | Lint 20417, written after this | Rewrite |
| Private constructor of a case class | 4 classes | `-Xsource:3`, which also reports classes that are fine | By hand |
| `scala.compat.java8` | 4 files | None | Mechanical |
| `scala.reflect.internal` | 3 files | Lint 20404, extended after this | By hand |
| `using` as an argument name | 2 | Lint 20413 | Rewrite |
| Array and `Seq` mixed in one expression, or `Array()` without a type | 4 | None | By hand |
| Structural call | 2 types | `-feature` | Java reflection |
| Implicit: two candidates, or found through a package prefix | 2 | `-Xsource:3` finds the second | By hand |
| Wildcard applied to a type lambda | 1 | None | By hand |

## Errors before porting

Scala 3 reported 14 errors in the first three modules on unchanged sources: 6 from one lambda parameter, 4 from private constructors, and one each from `do ... while`, a lambda parameter, reflection and an overloaded `toString()`.

For `app`, the first count means little:

| `app`, after fixing | Errors reported |
|---|---|
| nothing | 294 |
| what the lints reported | 274 |
| the 4 spread arguments, which no lint reported | 38 |
| those; replacing one library import removed about half | 42, in a later phase |
| the 41 projections and one wildcard | a compiler crash |
| the structural call that caused it | 3, for a missing jar |
| the class path | 0 |

A single syntax error stops the parser before the entity plugin runs, so every use of a member that the plugin adds is reported as missing. An error count from an unprepared module therefore says more about its syntax than about the work.

## Lints compared with Scala 3

After the first round of lint fixes, Scala 3 found two things in `format` and none in the other two modules. In `app` it found more. Five lints came out of this: 20414 (`do ... while`), 20415 (`toString()`), 20416 (empty varargs call), 20417 (spread after an infix method) and 20418 (projection on an abstract type). 20418 reports exactly the 41 places that Scala 3 rejects.

Decisions made once per kind of report:

- 20403, `Serializable` without a version, 645 hits: left alone. These classes are not known to be exchanged between two builds of the tool.
- 20416, 15 hits left: left alone in `format`, where the results are identical. The 6 in `app` wait for its test.
- 20409 reports two bounded wildcards in `app` that are fine. The lint is wrong there.
- A case class companion used as a function compiles on 3.9 at all sites here.

## Problems found elsewhere

- **Entity plugin, fixed.** It rejected a node whose type parameter is bounded by a type member of its class.
- **Scala 3.9.0, not reported yet.** A structural call with an array argument crashes the compiler, and `-Ycheck` fails on valid code with a default argument of `Vector.empty`. Both reduce to a few lines in `probes/obt/repros`.
- **The buildtool itself, on both compilers.** An invalid file mode such as `999` causes a `NullPointerException` instead of a message, and the order of some reported problems varies between runs.

## What `app` still needs

1. **A test that builds a small module with the buildtool.** This is the larger part of the remaining work. It is the only test that covers what matters: zinc, dependency resolution, the artifact cache and its fingerprints.
2. **Libraries.** `jib-core`, `jsonschema2pojo`, `jaxb-xjc`, `cxf-tools`, `scalaxb`, `freemarker`, `velocity`, `avro-compiler`, `jmustache` and some of `dht`'s are not available here. 1,726 lines are cut because of them, including `standardBuilder`, which the test needs. A stand-in for `jib-core` would bring that back.
3. **Two classes that exist only on 2.13.** `ThresholdProfiler.MessageString` can move to shared code. `JsonUpdaterReflectiveStub` belongs to the 2.13 entity plugin, so the name has to be enough.
4. **The trial edits as commits, one per cause**, with the test unchanged on 2.13 after each.

This is about building the tool with Scala 3. Building Scala 3 modules with the tool is a different task, and not covered.

## What the numbers say about a large codebase

- They support: few edits per line, nearly all possible on 2.13, and one source for both. Lints first pays off, because it removes the errors that hide others.
- They don't support a forecast by lines. The largest item in `app` is a single design choice, and another codebase has different ones.
- The buildtool has few macros, no stored entities and no DAL queries, the parts that were hardest elsewhere. Its dependencies were already ported, which is not counted here.
- Compiling is not behaving the same. The three tests cover the loaders, not JSON codecs, hashing or `app`.

## Repeating it

The scripts are in `probes/obt` and need `$S3_WORK` (outputs of the other probes) and `$OBT_WORK`.

| Step | Command |
|---|---|
| Lint | `lint.py`, `lint_app.py` |
| Compile | `build.py 213`, `build.py 3`, `build_app.py`, `check_app3.py app` |
| Test | `test.py 213`, `test.py 3` |
