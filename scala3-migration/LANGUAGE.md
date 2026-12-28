# Which Scala 3 features to allow

Until 2.13 is gone, shared code can only use what both compilers accept. This is a proposal for afterwards: a feature opens up once IntelliJ, the debugger and the incremental compiler handle it.

The weak spots are types that the compiler computes, such as transparent inline and match types. Everyday features work in IntelliJ, with some bugs, so there is no case for writing Scala 2 in Scala 3.

The evidence is open IntelliJ issues as of December 2026, release notes, and `probes/ide`, which runs the plugin's own code outside the IDE. Nothing here was tried in a running IDE.

| Feature | Proposal | Why | Enforced by |
|---|---|---|---|
| Enums, trait parameters, extension methods, opaque types | Allow | Supported | |
| `using` and named givens | Allow | Supported, and names can be searched for | Lint for anonymous top-level givens |
| Union and intersection types | Allow when written out | IntelliJ can infer a different type ([SCL-23807](https://youtrack.jetbrains.com/issue/SCL-23807)) | `-Winfer-union`, and a lint for inferred public types |
| Braces | Use everywhere | Moving indented code can still break it ([SCL-25029](https://youtrack.jetbrains.com/issue/SCL-25029)) | `-no-indent` and Scalafmt |
| Inline, transparent inline, quotes | Libraries only | Types need compiler-based highlighting; changes recompile every user | Lint with an allowlist |
| Transparent inline givens | Avoid | IntelliJ uses the declared type ([SCL-26120](https://youtrack.jetbrains.com/issue/SCL-26120)) | Lint |
| Match types, type lambdas, polymorphic functions | Libraries only | Typing gaps ([SCL-26557](https://youtrack.jetbrains.com/issue/SCL-26557)), readability | Lint |
| Context functions, `export`, `derives` | Libraries only | Open bugs ([SCL-25486](https://youtrack.jetbrains.com/issue/SCL-25486), [SCL-26461](https://youtrack.jetbrains.com/issue/SCL-26461), [SCL-24020](https://youtrack.jetbrains.com/issue/SCL-24020)) | Lint |
| Top-level definitions | Type aliases only | Move and evaluate bugs ([SCL-26448](https://youtrack.jetbrains.com/issue/SCL-26448), [SCL-26325](https://youtrack.jetbrains.com/issue/SCL-26325)) | Lint |
| Named tuples | Not in public APIs yet | The debugger shows `_1` ([SCL-23861](https://youtrack.jetbrains.com/issue/SCL-23861)) | Lint |
| Structural `new { }` | Query rows only | Find Usages misses the members ([SCL-25730](https://youtrack.jetbrains.com/issue/SCL-25730)) | Lint |
| Capture checking and other experimental features | Avoid | IntelliJ can't parse all of it | Lint on the import |

No combination of compiler flags we tried stops match types or transparent inline, so most rows need a lint. Checks in the entity plugin would also show in the editor, because compiler-based highlighting runs the module's plugins.

## Compiler-based highlighting

It removes false errors and gives transparent inline its real type, including PriQL's `new { }` rows. It does not help rename, Find Usages or the debugger, and it needs the module's dependencies to compile. One JetBrains issue measures 100 to 270 ms per check ([SCL-26515](https://youtrack.jetbrains.com/issue/SCL-26515)). It shows false errors in shared sources of cross-built BSP projects ([SCL-23703](https://youtrack.jetbrains.com/issue/SCL-23703)), which would affect us during the migration.

## What Optimus needs from the IDE

- An IntelliJ extension that describes the members the plugin adds, for source files. The one used on 2.13 has to be rebuilt.
- No extension for compiled jars, as long as the plugin doesn't mark user-visible members `Synthetic`. IntelliJ hides those.
- A comparison of IntelliJ's types with the Scala 3 compiler's. The [type system TCK](https://github.com/retronym/scala-type-system-tck) does this for 2.13 only.
