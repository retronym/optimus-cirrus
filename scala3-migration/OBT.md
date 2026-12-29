# The buildtool on 2.13 and Scala 3

The Optimus Build Tool, ported by following [PROCESS.md](PROCESS.md). It is the largest application in the public export, and it uses entities, zinc, coursier, jgit and JSON macros, so it is a better test of the migration than another library module would be. The counts are in [probes/obt/metrics.json](probes/obt/metrics.json).

## Status

| Module | Scala lines | 2.13 | Scala 3.9.0 | Tests, both compilers |
|---|---|---|---|---|
| `core` | 1,802 | compiles | compiles, no edits | covered through the others |
| `format` | 14,057 | compiles | compiles | 2 of 2, identical results |
| `runconf` | 4,110 | compiles | compiles | 1 of 1, identical results |
| `app` and `rest` | 51,567 | compiles, without 328 lines | compiles | `app`: 1 of 1, identical results. `rest`: none |
| `htmlreport` | none, 3,943 of Java | not built yet | not built yet | none |

The 328 lines use packages that the public export lacks. They compare the artifacts of two builds, and are left out on both compilers.

The test of `app` builds a small workspace of two modules, in Scala and Java, with the buildtool. It covers the loaders, dependency resolution from a local Maven repository, zinc, the artifact cache and its fingerprints. It builds six times: from scratch, unchanged, after a change to a method body, after a change to a signature, with an error, and repaired. It then runs the command line twice, for a build that fails and one that succeeds. The 463 lines it records include the fingerprints and the hash of every class file built, and a buildtool compiled with Scala 3 gives the same ones.

The workspace itself is Scala 2.13 in both cases. Building Scala 3 modules with the tool is a different task, and not covered.

## Silent changes

These compiled without a warning and behaved differently.

| Change | Effect | Found by | Lint |
|---|---|---|---|
| A `private val` of a trait loses its generic signature | args4j couldn't read the element type of an argument, and the buildtool stopped before doing anything. The fix is `protected` | Test of `app` | 20419, written after this |
| `NativeLibraries()` calls `apply(includes: FilePath*)`, which gets an empty `ArraySeq` instead of `Nil` | The two are equal, so nothing failed, but 72 of the 217 lines that the run configuration test records differed | Test of `runconf` | 20416, written after this |

A third was avoided. In `SandboxedInputsImpl` two `Ordering`s fit, and Scala 3 reports an ambiguity. The one chosen decides the order of a fingerprint, so picking the other would have changed cache keys without any error. The code now names the type for which only the ordering that 2.13 uses fits.

Two bugs in the Scala 3 entity plugin also showed up only when running, see below.

## What it took

| | `core`, `format`, `runconf` | `app`, `rest` |
|---|---|---|
| Files touched | 8 of 172 | 35 of 315 |
| Lines added, removed | 16, 23 | 181, 165 |
| Files in version folders | 0 | 0 |

That is under 0.4% of the lines. In `app`, more than half of them have one cause: 41 uses of `A#A`, a projection on a type parameter, in the API of the artifact cache.

| Cause in `app` | Sites | Found on 2.13 by | Kind of edit |
|---|---|---|---|
| `A#A` on an abstract type | 41 | Lint 20418, written after this | Needs thought: one redesign of the type parameter, then mechanical |
| Lambda parameter with a type but no parentheses | 5 | `-Xsource:3` | Rewrite |
| `format (xs: _*)` | 4 | Lint 20417, written after this | Rewrite |
| Private constructor of a case class | 4 classes | `-Xsource:3`, which also reports classes that are fine | By hand |
| `scala.reflect.internal` | 3 files | Lint 20404, extended after this | By hand |
| Class of the 2.13 entity plugin | 2 | None | By hand: load it by name, or move it to shared code |
| `using` as an argument name | 2 | Lint 20413 | Rewrite |
| Array and `Seq` mixed in one expression, or `Array()` without a type | 4 | None | By hand |
| Structural call | 2 types | `-feature` | Java reflection |
| Implicit: two candidates, or found through a package prefix | 2 | `-Xsource:3` finds the second | By hand |
| Wildcard applied to a type lambda | 1 | None | By hand |
| Private val of a trait, read by reflection | 1 | Lint 20419, written after this | `protected` |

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

These counts are from before 1,600 lines of `app` were brought back by fetching their libraries. Those lines added no errors. With only the lints' edits applied, the whole module has 30 errors in 19 files.

A single syntax error stops the parser before the entity plugin runs, so every use of a member that the plugin adds is reported as missing. An error count from an unprepared module therefore says more about its syntax than about the work.

## Lints compared with Scala 3

After the first round of lint fixes, Scala 3 found two things in `format` and none in the other two modules. In `app` it found more. Six lints came out of this: 20414 (`do ... while`), 20415 (`toString()`), 20416 (empty varargs call), 20417 (spread after an infix method), 20418 (projection on an abstract type) and 20419 (private val of a trait). 20418 reports exactly the 41 places that Scala 3 rejects.

Decisions made once per kind of report:

- 20403, `Serializable` without a version, 648 hits: left alone. These classes are not known to be exchanged between two builds of the tool.
- 20416, 17 hits left: left alone. The results of the tests are identical with them.
- 20419, 2 hits left: left alone, because the annotation names the class that reads the value.
- 20409 reports two bounded wildcards in `app` that are fine. The lint is wrong there.
- A case class companion used as a function compiles on 3.9 at all sites here.

## Problems found elsewhere

- **Scala 3 entity plugin, fixed, with checks in its own tests.**
  - It rejected a node whose type parameter is bounded by a type member of its class.
  - It told the loom agent to queue calls of nodes that return `Unit`. The agent failed on 35 methods of `app`. It left most of them unoptimised, but in 5 classes it had already changed the jumps, and those classes didn't load.
  - It told the agent to queue calls of `super` in the nodes of a trait, for which the agent looks up a method that doesn't exist.
- **The agent, on both compilers, not fixed.** When it gives up on a method, it can leave it half changed, which is what turned the second bug into a `VerifyError`.
- **Loom mode, on both compilers.** A node that waits keeps its thread, and the buildtool stalls for good when the graph has few threads: with 4 it hangs, with 18 it doesn't. The test asks for 64.
- **Scala 3.9.0, not reported yet.** A structural call with an array argument crashes the compiler, `-Ycheck` fails on valid code with a default argument of `Vector.empty`, and the private val above. All reduce to a few lines in `probes/obt/repros`.
- **The buildtool itself, on both compilers.** An invalid file mode such as `999` causes a `NullPointerException` instead of a message, the order of some reported problems varies between runs, and it can't parse a JDK version with four parts, such as `21.0.12.1`.

## What is left

- `rest` has no test, and `htmlreport` hasn't been built. It is Java only.
- The generators, web, Python, C++ and Docker builds of `app` compile, but the test doesn't run them.
- The test starts the graph without a DAL, which the export doesn't have. Apart from that it uses the real `main`.

## What the numbers say about a large codebase

- They support: few edits per line, nearly all possible on 2.13, and one source for both. Lints first pays off, because it removes the errors that hide others.
- They don't support a forecast by lines. The largest item in `app` is a single design choice, and another codebase has different ones.
- Compiling was the smaller part. After `app` compiled without errors, four more things stopped it from running: the private val, two plugin bugs and a jar missing from the class path. No compiler or link check reported any of them.
- The buildtool has few macros, no stored entities and no DAL queries, the parts that were hardest elsewhere. Its dependencies were already ported, which is not counted here.
- The first real application found two plugin bugs that the platform's own tests and examples had not. Expect more from the next one, and plan to run something real early.

## Repeating it

The scripts are in `probes/obt` and need `$S3_WORK` (outputs of the other probes) and `$OBT_WORK`.

| Step | Command |
|---|---|
| Lint | `lint.py`, `lint_app.py` |
| Libraries | `libs.py` |
| Compile | `build.py 213`, `build.py 3`, `build_app.py`, `check_app3.py app` |
| Load every class with the agent | `load_app.py 213`, `load_app.py 3` |
| Test | `test.py 213`, `test.py 3`, `test_app.py 213`, `test_app.py 3` |
