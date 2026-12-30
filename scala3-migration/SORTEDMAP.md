# Why `sortedMap.apar.map(...)` could lose its order on Scala 3

**Not a Scala 3 bug.** `buildFromMapOps` in `MapBuildFromImplicits.scala` was bounded by `immutable.Map`, so the implicit for sorted maps was not the more specific of the two. Scala 3 then applies a documented tie-break: an implicit without implicit parameters is preferred. 2.13 never compares the two, because its type inference does not find that the general one fits.

- **Upstream:** no behaviour to report. A comment in the Scala 3 compiler states the tie-break backwards; correcting it is optional.
- **Library:** `buildFromMapOps` is now bounded by `scala.collection.Map`, which keeps the order on both compilers. The rest of this page describes the code without that fix.
- **Not covered by the fix:** mapping a sorted map to keys without an `Ordering`. 2.13 returns an `Iterable` with every pair, Scala 3 a `Map`, so pairs with equal keys are dropped.
- **Lint:** not worth a general one. `probes/implicits` finds this difference wherever it happens.

`probes/implicits/sortedmap/run.sh` runs the examples and variants on 2.13.18 and 3.9.0.

## The bounds are unrelated

`MapBuildFromImplicits.scala` imports `scala.collection.SortedMap`, but not `scala.collection.Map`, so an unqualified `Map` there is `Predef`'s:

| Implicit | Bound on `CC` | Implicit parameters |
|---|---|---|
| `buildFromSortedMapOps` | `collection.SortedMap` | `Ordering[K]` |
| `buildFromMapOps` | `immutable.Map` | none |

A `collection.SortedMap` need not be an `immutable.Map`, so neither bound is tighter. The standard library has the same two implicits in one object and bounds both by the `collection` types. There the sorted one is more specific, and both compilers resolve to it.

## Minimal example

No collections and no higher-kinded types are needed. 2.13 prints `sorted`, Scala 3 `general`:

```scala
trait Ops[+C]
trait Sorted                           // collection.SortedMap
trait IMap extends Ops[IMap]           // immutable.Map
trait ISorted extends IMap with Sorted // immutable.SortedMap: an Ops[IMap], not an Ops[ISorted]

class Build[-From](val name: String)

implicit def sorted[C <: Sorted](implicit o: Ord): Build[C] = new Build("sorted")
implicit def general[C <: IMap with Ops[C]]: Build[C] = new Build("general")

implicitly[Build[ISorted]].name
```

Varying one thing at a time, in `Shape.scala`, which keeps the higher-kinded signatures:

| Change | 2.13 | Scala 3 |
|---|---|---|
| None | sorted | **general** |
| Only `sorted` is implicit | sorted | sorted |
| Only `general` is implicit | **none found** | general |
| `general` bounded by `collection.Map` | sorted | sorted |
| `sorted` bounded by `immutable.SortedMap` | sorted | sorted |
| `general` in a parent trait | sorted | sorted |
| No `Ordering` on `sorted`, or one on both | sorted | ambiguous |
| `Ordering` on `general` instead | sorted | sorted |
| No `MapOps` bound on `general` | ambiguous | general |
| No `SortedMapOps` bound on `sorted` | sorted | general |
| `That` given as the sorted map | sorted | sorted |
| `From` invariant in `BuildFrom` | sorted | sorted |
| Other declaration order, or `given` | sorted (`given` does not apply) | general |

So `buildFromSortedMapOps` is eligible on Scala 3. It is tried, it succeeds, and it loses the comparison. Three things decide the result: unrelated bounds, an implicit parameter on only one side, and the F-bound that makes the general one ineligible on 2.13. The undetermined `That` and the contravariant `From` matter only because they allow `CC` to be a supertype of the actual collection.

## Where the compilers diverge

### 1. Is the general implicit eligible?

Its `CC` must satisfy `CC <: Map with MapOps[_, _, CC, _]`. An `immutable.SortedMap` is a `MapOps[_, _, Map, _]`, so `CC = SortedMap` is invalid, while `CC = Map` is valid because `BuildFrom` is contravariant in `From`.

- **2.13** infers `CC = SortedMap` from the expected type without regard to the bound, then checks the bound and rejects the candidate. A comment in [`typedImplicit1`](https://github.com/scala/scala/blob/v2.13.18/src/compiler/scala/tools/nsc/typechecker/Implicits.scala#L1014-L1036) says that inference does not check bounds. `-Vimplicits` with only the general implicit in scope prints `nonconformant bounds`. Only the sorted one is left, so there is nothing to rank.
- **Scala 3** keeps the bound in the constraint. Adding the lower bound `SortedMap` tests it against the upper bound, in [`addOneBound`](https://github.com/scala/scala3/blob/3.9.0/compiler/src/dotty/tools/dotc/core/ConstraintHandling.scala#L350), and that test raises the lower bound to `Map`. The typed tree has `general[IMap, Int, Int, Int, Int]`.

### 2. Which one is preferred?

Only Scala 3 gets here. Output of a 3.9.0 compiler with a print statement in [`compare`](https://github.com/scala/scala3/blob/3.9.0/compiler/src/dotty/tools/dotc/typer/Applications.scala#L2350-L2392):

```
compare(sorted, general) scheme=Intermediate owner=0 wins1=false wins2=false
  draw; sorted has implicit params: true, general: false
```

Neither type is as specific as the other and both have the same owner, so it is a draw. `compare` then returns the alternative without implicit parameters. This step does not depend on `-source`. No warning is given at `3.0-migration` or `3.9`.

If 2.13 did find both eligible, [`isStrictlyMoreSpecific`](https://github.com/scala/scala/blob/v2.13.18/src/compiler/scala/tools/nsc/typechecker/Infer.scala#L940) would be false both ways and the call would be ambiguous. That is the result without the `MapOps` bound. `-Xsource:3-cross` brings neither the inference nor the tie-break to 2.13.

## What the specifications say

| | Scala 2 specification | Scala 3 reference | 2.13 | Scala 3 |
|---|---|---|---|---|
| General implicit fits | Yes | Yes | No | Yes |
| Then | Ambiguous | General | Sorted | General |

**Inference.** The [Scala 2 specification, 6.26.4](https://scala-lang.org/files/archive/spec/2.13/06-expressions.html#local-type-inference) asks for a substitution where "All type parameter bounds are respected", and makes it an error only "if no such substitution exists". One exists here, so 2.13 is the compiler that deviates. This is a known kind of limitation: [scala/bug 5298](https://github.com/scala/bug/issues/5298), open, is about inference ignoring bounds.

**Ranking.** The [Scala 2 specification, 6.26.3](https://scala-lang.org/files/archive/spec/2.13/06-expressions.html#overloading-resolution) has only relative weight: one point for the type, one for the owner. The weights are equal here, which is an error. It never supports resolving to the sorted implicit.

**Tie-break.** Item 7 of [Changes in Implicit Resolution](https://docs.scala-lang.org/scala3/reference/changed-features/implicit-resolution.html) amends that section. An alternative is also more specific if "the relative weights are the same, and A takes no implicit parameters but B does". That is this case exactly. The specification chapters in the Scala 3 repository still have the Scala 2 text.

## History

- [scala/scala3 PR 5925](https://github.com/scala/scala3/pull/5925), February 2019, added a tie-break the other way round: more implicit parameters win.
- [PR 6071](https://github.com/scala/scala3/pull/6071), March 2019, reversed it, because `Nil.sum` made the compiler search ever larger tuple orderings. It first shipped in Dotty 0.14.0.
- [Issue 7075](https://github.com/scala/scala3/issues/7075), August 2019, reported that the reference and a compiler comment still described the first rule. A reply there confirms that the reversal was the decision. The reference was corrected. [The comment on `compare`](https://github.com/scala/scala3/blob/3.9.0/compiler/src/dotty/tools/dotc/typer/Applications.scala#L2155-L2157) was not, and is still wrong on `main` as of 28 December 2026.

`tests/run/implicit-specifity.scala` and `tests/run/overloading-specifity.scala` test the rule. I found no issue about this combination with the inference difference.

Every Scala 3 version tried resolves the general implicit: 3.0.2, 3.2.2, 3.3.6 to 3.3.9, 3.4.2, 3.5.2, 3.6.4, 3.7.4, 3.8.0, 3.8.1, 3.9.0, 3.9.1-RC1, 3.10.0, 3.10.1, 3.10.2-RC3 and the nightly of 27 December 2026.

## What other code is affected

The tie-break alone cannot silently change code that compiles on 2.13 when both implicits are eligible there, since that is an ambiguity error, unless the code relies on such an error to reject a candidate. The silent changes start with a candidate that only Scala 3 finds eligible. That takes:

1. A type parameter that occurs in its own bound, such as `CC[X] <: Ops[X, CC]` or `A <: Comparable[A]`.
2. A search for a subclass that does not refine that bound, but whose parent satisfies it.
3. A position that accepts the parent: a contravariant type class such as `BuildFrom`, or the argument of an implicit conversion.

The new candidate then has one of these effects:

| Compared with what 2.13 resolves | Effect on Scala 3 |
|---|---|
| More specific, or in a more derived owner | **Silently replaces it** |
| A draw, and only the other has implicit parameters | **Silently replaces it** |
| A draw otherwise | Ambiguity error |
| Less specific | None |
| 2.13 finds nothing | Code that 2.13 rejects compiles |

### Keys without an `Ordering`

This is the first row, in the same library file. `buildFromSortedMapOps` fails on both compilers for want of an `Ordering`. 2.13 falls back to `buildFromMapOpsToIterable`. Scala 3 finds `buildFromMapOps`, which has priority over it.

```scala
SortedMap((1 to 9).map(i => i -> i): _*).apar.map { case (k, v) => Parity(k % 2) -> v }
```

2.13 returns 9 pairs, Scala 3 a `Map` of 2. This was run with the compiled `scala_compat` and the stand-in for `.apar.map` that `SortedMaps.scala` uses. None of the 12,010 compared calls does this. Neither fix below changes it. [LINTS.md](LINTS.md) has a row for it. Scala 3's result is the more sensible one, so the way to align them is to add an implicit for 2.13 only, in a parent trait: `BuildFrom[Map[K0, V0], (K, V), Map[K, V]]`. That gives a `Map` of 2 on 2.13. It is ambiguous on Scala 3, so it can't be shared source.

### The standard library

With an `Ordering`, its `BuildFrom` implicits resolve alike. Without one, 2.13 reports an error, while Scala 3 compiles and builds an unsorted `Map` or `Set`. That affects new code only.

### Elsewhere in Optimus

A text search for implicits with such a bound found no other type class instance that competes with a second one. `DateConversions.comparableToOrdered[A <: Comparable[A]]` has the shape as a conversion: Scala 3 can apply it to a `java.sql.Timestamp`, which 2.13 does not. It adds conversions rather than replacing any.

## Fix

Either of these gives a `TreeMap` on both compilers:

- **Applied:** bound `buildFromMapOps` by `scala.collection.Map`. The sorted implicit becomes the more specific one, as in the standard library, and no longer depends on a tie-break.
- Move `buildFromMapOps` to a parent trait. The types still draw, and the owner decides.

`probes/implicits/run.sh` fails if the order is lost with the compiled library.
