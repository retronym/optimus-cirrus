# Handover

What the spike showed, what it could not show, and what to do first in the monorepo. [PLAN.md](PLAN.md) has the detail behind each statement.

## Conclusion

The migration is feasible under the constraint that one source tree compiles on 2.13 and Scala 3 throughout. On the public export, the platform, the example programs and one real application, the buildtool, do so and give the same results on both.

What remains uncertain is cost, not feasibility, and it depends on counts that only the monorepo can give. The one technical obstacle without a complete answer is stale incremental builds.

## What was shown

| Area | Evidence | Limit |
|---|---|---|
| Entity plugin | Works on the released 3.9.0 compiler. 205 of 208 small programs get the same errors as on 2.13 | Coding standards are not ported. Loom only |
| Platform | All eight dal, platform and profiler modules, `core`, `priql` and the 13 modules below `core` compile through every phase | 9,776 lines that need internal sources were cut |
| Stored entities | 112 of 112 results match, and what is stored is identical | An in-memory store, not a real DAL |
| Queries | 126 of 126 in-memory queries match, and the SQL of 11 projected queries | No query ran on a real database |
| User code | 46 of 46 runs of the example programs print the same | Small programs |
| An application | The buildtool: 1,462 of 1,462 recorded lines match, including the hash of every class file it builds. 43 of 487 files changed, under 0.4% of the lines | It has few macros, no stored entities and no DAL queries |
| Runtime reflection | `optimus.reflect` has the API of `scala-reflect` on both compilers. Storage needs no reflection | The field lists of the DAL schema still use it |
| Speed | See below | Small benchmarks on one machine |

## Speed

Scala 3 runs graph code as fast as 2.13 does in loom mode. Loom itself is much faster than state machines for `@async` calls, and somewhat slower in two cases.

| Case, time in µs | 2.13, state machines | 2.13, loom | Scala 3, loom | Loom / state machines | Scala 3 / 2.13 loom |
|---|---:|---:|---:|---:|---:|
| 4,095 plain `@async` calls | 235 | 2.1 | 2.1 | 0.01 | 0.99 |
| 1,000 `@async` calls in a sequential fold | 111 | 52 | 49 | 0.47 | 0.95 |
| 1,000 lookups of cached nodes | 46 | 36 | 38 | 0.78 | 1.06 |
| 1,600 new nodes, each calling two others | 776 | 912 | 877 | 1.18 | 0.96 |
| 100 scenarios with one tweak | 191 | 194 | 192 | 1.01 | 0.99 |
| 2,000 nodes in one parallel map, 1 thread | 1,720 | 1,679 | 1,708 | 0.98 | 1.02 |
| The same, 8 threads | 1,151 | 1,130 | 1,145 | 0.98 | 1.01 |
| Nested parallel maps, 1,365 nodes, 1 thread | 1,170 | 1,088 | 1,122 | 0.93 | 1.03 |
| The same, 8 threads | 334 | 343 | 363 | 1.03 | 1.06 |
| 500 rows that each wait twice for a batched request, 8 threads | 349 | 382 | 379 | 1.10 | 0.99 |
| Collections and closures, no nodes | 44 | 44 | 54 | 0.99 | 1.23 |

Each number is the mean of three JVMs per variant on an Apple M5 Pro with JDK 21. Differences below about 10% are within the variation between runs. `probes/perf` has the code.

- **Loom against state machines.** A plain `@async` call costs a method call instead of about 57 ns. Deep recursion through new cached nodes is 11 to 24% slower, and waiting for batched requests 7 to 12% slower.
- **Scala 3 is about 23% slower on code full of small tuples.** 3.9.0 boxes the elements of a pair such as `(i + s, i)`, which 2.13 doesn't. The fix, [scala/scala3 PR 27927](https://github.com/scala/scala3/pull/27927), was merged on 28 December 2026 and is in no release yet.
- **Whole programs.** Four of six example programs take the same time from start to exit. The two query programs take 0.2 s longer on Scala 3, 2.1 s against 1.9 s. The time goes to JIT compilation: with only the C1 compiler, both builds of the one checked take 1.1 s.
- **Compiling.** The buildtool's 51,000-line main module takes 18.2 s with Scala 3 and 19.1 s with 2.13 in loom mode, from a cold JVM. It doesn't compile in state machine mode, because of an internal error in the 2.13 plugin.

These are small cases on one machine, with an in-memory DAL. They would show a serious regression in the compiler or the plugin. They don't predict the speed of an application, or of loom when many nodes wait for a slow server.

## What was not shown

- **The size of the job.** Nobody has counted the monorepo's own macros, uses of reflection, libraries without a Scala 3 build, or places that store Java-serialized objects.
- **A real DAL**, a distributed run, and processes from both builds working together. Java-serialized objects mostly can't cross between the builds, so processes that exchange them have to switch together.
- **Load.** In loom mode a waiting node keeps its thread. The buildtool stalls for good with 4 graph threads, on both compilers. How many threads a real workload needs is unknown.
- **Building Scala 3 modules with OBT.** The buildtool itself runs on Scala 3; it can't build Scala 3 modules yet.
- **The IDE.** The extension that shows IntelliJ the members of entities has to be rebuilt for Scala 3. Nothing was tried in a running IDE.

## Decisions to make

The first two hold up other work.

| Decision | Recommendation | Why |
|---|---|---|
| Spelling of `given` in user code | An alias, with the backticks as a stopgap | `given` is a keyword in Scala 3. Backticks work on both compilers but are awkward in the most used call of the API |
| Target version | 3.9, if the fixes below reach a 3.9 release | It is the current LTS. The incremental compilation fixes and the tuple fix are only on the main branch |
| Private 2.13 build | For diagnostics, not for new syntax | A warning where 2.13 and Scala 3 resolve an implicit differently saves more than any backport, and new syntax also needs IDE support |
| Scala 3 features to allow | The list in [LANGUAGE.md](LANGUAGE.md) | It follows what the IDE and the incremental compiler handle today |
| Query rows with `new { }` | Move to named types | They lose their members on Scala 3 in some positions, and changes to them can leave stale builds |
| Field lists of the DAL schema | Leave them on reflection for now | Moving them changes the field order that callers see |

## The first month in the monorepo

All of this happens on 2.13 and is worth having even if the migration stops there.

1. **Count.** Run the lints over everything, and run tests and applications with the agent's reflection counter (`-Doptimus.monitor.scalaReflection=<directory>`). List macros, libraries without a Scala 3 artifact, and stored or exchanged Java-serialized objects. This gives the first credible estimate.
2. **Stop the backlog growing.** Ban new `scala-reflect` imports, new macros and code that depends on generated class names.
3. **Pin what is stored.** Add golden files for the names that applications store or send, as `probes/names` does here.
4. **Try one real module.** Choose one with entities, queries and a macro of its own, turn on `-Xsource:3-cross`, and record what changes in behaviour as well as what fails to compile.
5. **Try loom mode under load.** The Scala 3 build has no state machines, so loom has to be acceptable on 2.13 first. This needs no Scala 3 at all.

[LOOP.md](LOOP.md) proposes how to do the rest at scale, with agents making the edits and the compilers judging them.

Stop and reconsider if the count finds many user-written macros or an essential library with no Scala 3 build, if loom mode is unacceptable under load, or if the incremental compilation fixes don't reach a release.

## What to take from this branch

Keep the two pull requests as references, and land the parts that help 2.13 as small separate ones. In this order:

1. Bugs that affect 2.13 today: by-name tweaks and tweak handlers in loom mode, the loom compiler's invalid variable tables, and the lists of personal data and owners.
2. The lints, and the golden files for stored names.
3. `optimus.reflect` on 2.13, where it is `scala-reflect` under another name, then the change of imports.
4. Type descriptors and class records, which take reflection out of storage. A small program that stores entities starts 0.6 s faster on 2.13.
5. Source edits that both compilers accept, module by module.

The Scala 3 macros and the Scala 3 entity plugin follow once OBT can build them. The plugin is prototype code in `probes/plugin`; its tests are worth keeping even if it is rewritten.

Open upstream: the fix for lookups from several threads in [tasty-query PR 484](https://github.com/scalacenter/tasty-query/pull/484), and the compiler fixes listed in PLAN.md under repeatable output and incremental compilation.

## Questions the teams will ask

1. **Do we have to stop work, or fork?** No. One source tree compiles on both versions throughout, with version folders only where needed.
2. **How much of our code will change?** The buildtool needed under 0.4% of its lines. Expect more in code with macros, reflection or complex queries.
3. **Can tools make the changes?** Many of them. Nearly all the edits also work on 2.13, so they can be made and released early.
4. **How will we know that behaviour hasn't changed?** By comparing the two builds: what each compiler resolved, nodes, query trees and stored names. `probes/implicits` compares the implicit, overload and number conversion in 288,307 places, and 99.9% are the same. It found one changed result here, which is fixed, and four kinds of change that are harmless in this code but may not be in the monorepo. [LINTS.md](LINTS.md) has them. This finds much that compiling does not, but not everything, so application tests still matter.
5. **Is our stored data safe?** Entities that go through the DAL's picklers are stored identically here. Java-serialized data is not safe across the builds and needs an audit.
6. **What about our own macros and reflection?** A macro needs a second implementation for Scala 3. Most code that uses reflection should need only a different import.
7. **Will it be faster?** About the same. Loom makes `@async` calls much cheaper, and a small program that stores entities starts 0.6 to 0.8 s sooner, because storage no longer uses reflection. Both gains are available on 2.13.
8. **What will hurt day to day?** Slower CI while every shared module is built twice, IDE errors that the compiler doesn't have, and 2.13 syntax in shared code until 2.13 is gone.
9. **Can we roll back?** Yes, for as long as 2.13 keeps building. Once Scala 3 processes write data, only if 2.13 can read it, so test that before the first switch.
10. **How long will it take?** No date is credible before the count in the first month.
