# Scala 3 migration: spike and plan

Status: spike. Measurements were taken with Scala 2.13.18 and 3.9.0 on JDK 21; `probes/` reproduces them.

## Constraint

User code cross-compiles on Scala 2.13 and Scala 3 from one source tree, on main, for the whole migration. Version-specific source folders are allowed in places. A forked migration branch is ruled out because drift across the monorepo is unmanageable.

The repo has done this once already for 2.12 to 2.13: `scala-2.12/` and `scala-2.13/` folders, `@staged` conditions, `scala_compat` shims, and a source rewriter in `stagingplugin`. The same mechanisms carry over.

## What the spike found

### The entity plugin can be ported to a stock Scala 3 compiler

This was the largest unknown. `entityplugin` rewrites trees before typer, hooks into typer through analyzer and macro plugins, and leans on scalac's `async` phase. Scala 3 has no equivalent of the last two, and its documentation describes standard plugins as running after typer.

`probes/plugin` is a small *standard* plugin that passes on released 3.3.7, 3.9.0 and 3.10.1 (no nightly, no research plugin). It shows:

| Needed by Optimus | Today | Shown on Scala 3 |
|---|---|---|
| Add `Entity` parent, synthesize companion | `optimus_adjustast`, before namer | Phase between `parser` and `typer`; separately compiled user code sees the members |
| `PropertyInfo` vals typed from members with inferred types | `MacroPlugin` and `AnalyzerPlugin` | Emit an untyped lambda and leave the type to inference |
| `foo$queued`, absent from the API but callable from later compilation runs | `InfoTransform` after pickler | `DenotTransformer` after pickler |

Not shown: property info for nodes *with* parameters, overloads, type parameters, async default getters, the real `Entity` hierarchy, incremental compilation, or IDE support. Running a phase before typer works but is undocumented, so we want an agreement or a test upstream.

### Loom mode removes the need for an async transform

With `-P:entity:loom:true` the plugin emits `null` bodies for `$queued` and `$newNode` and records metadata in `@loom`; `entityagent` supplies the behaviour at class load. A Scala 3 plugin that supports only loom mode needs no state machine. The alternative is porting the `async` phase to dotc.

The agent has to learn dotc's lambda naming: it strips the prefix `$anonfun$`, whereas dotc emits `method$$anonfun$1`.

### Most of the errors come from a few macros

Errors when typechecking each module on Scala 3 in migration mode, against dependencies built with 2.13. "After port" adds Scala 3 versions of two macros, `Logger` and `SourceLocation` (about 120 lines, `probes/corpus/port3`).

| Module | Lines | Errors | After port |
|---|---:|---:|---:|
| annotations | 260 | 0 | |
| collections | 3,472 | 0 | |
| scala_compat | 1,907 | 33 | |
| core_macro | 1,008 | 36 | |
| spray_json | 3,401 | 101 | |
| utils | 6,959 | 48 | 41 |
| breadcrumbs | 6,308 | 76 | 8 |
| instrumentation | 7,710 | 147 | 8 |
| core | 76,517 | 641 | 252 |

Of `core`'s remaining 252, 180 are in files that define macros or use runtime reflection. The other 72 are spread over 27 files, and some of those come from stubs of internal `msjava` libraries.

Limits of these numbers: checking stops at pickling, so later phases may add errors; a typer error can hide others; `core`'s own 2.13 baseline still has 30 errors from missing internal libraries; nothing here measures silent changes in meaning.

### Source incompatibilities users will meet

- **`given` is a keyword.** `given(tweaks) { ... }` is core Optimus API. `` `given` `` compiles on both; an alias would read better. This repo has about 73 uses in 29 files.
- **`f _` on a by-name parameter** is an error under `-Xsource:3` and Scala 3. 105 uses in `core`. Check that `() => f` keeps the behaviour the graph relies on before rewriting.
- `{ x: T => ... }` needs parentheses, `do ... while` is gone. Both are mechanical.
- Implicit definitions need result types, or they can fail to resolve in the same file (most of `spray_json`).
- Calls that omit `()` stop compiling when an overload takes a parameter (`JsValue.toString`).
- Private type parameter names can clash with inherited ones, and wildcard-import precedence differs (`@loom` in `CoreAPI`).

### Existing bug found on the way

`TypeInfo.structuredPropertyNamesFilter` compares an ASM `Type` with the int constant `Type.VOID`, so the check is always true and void methods are not filtered. Scala 3 rejects the comparison. `Type.VOID_TYPE` looks like the intent.

## Phases

### 0. Drop 2.12: TODO

Frees the version-folder and `@staged` machinery for 2.13 and 3.

- Delete `scala-2.12/` (36 files, 4,687 lines) and fold `scala-2.13/` into the main folders.
- Resolve the 2.13 branches of `@staged` conditions and `is212` checks in the plugins, `Async.scala` and `Typer.scala`.
- Keep `optimus.scalacompat` and `scala212.DefaultSeq` as they are: user code depends on them, so removing them is separate work.

### 1. Common subset, enforced on 2.13: TODO

- Turn on `-Xsource:3-cross` per module, with migration warnings as errors once clean.
- Extend `RewriteComponent` for the mechanical changes above, so the monorepo gets the same rewriter it had for 2.13.
- Decide the `given` spelling.

### 2. Build: TODO

- OBT builds a module for both versions, with `scala-2.13/` and `scala-3/` folders and an allowlist of modules that must pass on 3.
- Each version gets its own third-party classpath. Audit libraries without a `_3` artifact; `kafka` core is one.

### 3. Macros: STARTED (prototype)

104 definitions in 24 files. Keep the signature the same in both version folders and put only the implementation behind the split.

| Group | Definitions | Approach |
|---|---:|---|
| `Logger` | 30 | `inline def`. Prototype done |
| PriQL (`Query`, reified lambdas, `TypeInfo`) | 30 or so | Real design work: rebuilds the relational tree from user lambdas |
| Pipes and conditionals (`MiscUtils`) | 9 live | `inline def` with no quotes |
| Source positions | 3 | Small quotes macros. One prototyped |
| Copy-with (`applyDynamicNamed`) | 6 | Quotes macro |
| Others | remainder | Case by case |

### 4. Entity plugin for Scala 3, loom only: TODO

- Extend the probe until one real entity file from `examples_platform` compiles and runs.
- Fix the agent's lambda-name assumptions.
- Port the checks (`refchecks`, `apicheck`, coding standards) after the transforms. They report but do not change code.

### 5. Modules, in dependency order: TODO

annotations, collections, scala_compat, core_macro, spray_json, utils, breadcrumbs, instrumentation, core, then platform, priql and dal.

### 6. Prove equivalence: TODO

- Diff what each compiler resolved at each call site, as in the [migration oracle design](https://github.com/retronym/research/tree/main/scala2-to-3-llm-migration).
- For Optimus, also diff node structure: which calls became nodes, and the `@loom` metadata per class.
- Serialization between a 2.13 process and a Scala 3 process (distribution, persisted entities) needs its own test plan.

### 7. User code, flip, de-cross: TODO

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

## Open decisions

1. Can the Scala 3 build be loom-only?
2. How should `given` be spelled in user code: backticks or an alias?
3. Which Scala 3 line to target? The spike used 3.9.0; confirm its LTS status.
4. Is a private 2.13 build acceptable for language backports, or only for diagnostics?

## Future work

- PriQL macro design.
- `scala-reflect` replacement in `TypeInfo`, pickling and the REPL.
- IDE support for members synthesized before typer.
