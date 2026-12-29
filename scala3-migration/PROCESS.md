# How to make a module compile on 2.13 and Scala 3

Follow these steps for one module at a time, in dependency order. [OBT.md](OBT.md) is a worked example, with the commands, commits and counts of each step.

Most of the work happens on 2.13, before Scala 3 is involved. Changes made there are small, can be reviewed by people who don't know Scala 3, and ship at once. The Scala 3 build then has little left to report. Each step ends with a check, and the next one starts only when it passes.

## 0. Baseline

Compile the module on 2.13, unchanged, with the options that production uses. Everything the module depends on must already build on both compilers.

Fetch missing libraries rather than leaving out the code that uses them. In the buildtool, cutting that code first also cut what the main test needed.

**Check:** 2.13 compiles without errors. Whatever has to be left out is listed, with the reason.

## 1. Pin the behaviour

Run the module's tests on 2.13. Where coverage is thin, add tests that record what the code does today: parsed and printed forms, orderings, hashes, error messages, stored or transmitted bytes. Do this before any edit, or the tests record the edits too.

Prefer a few integration tests that push real input through the whole module to many tests of single classes. They reach more of the code that can change silently, and need little work to run on both compilers.

For an application, start at least one test from its real `main`. Parsing the command line is code too, and in the buildtool it was the first thing to fail on Scala 3.

Write them so that both compilers can compile them, and print results to a file that can be compared. A test that only passes or fails hides a difference that nobody thought to assert.

**Check:** the results are the same in two runs on 2.13, one of them with `-XX:+UnlockExperimentalVMOptions -XX:hashCode=0`, and committed. That option randomises identity hash codes, which otherwise repeat between runs often enough to hide an order that depends on them.

## 2. Lint on 2.13

Run the migration lints, `-Xsource:3`, `-Xlint` and `-Wnumeric-widen` on the module. Sort each kind of report into one of three groups:

| Group | Do |
|---|---|
| Compiles, but behaves differently on Scala 3 | Fix every one now. Nothing later is sure to find them |
| Does not compile on Scala 3 | Fix now, by rewrite where there is one |
| Advice, or only matters for some uses | Decide once per kind, not per site, and write down the decision |

One commit per kind of report, with rewrites apart from edits made by hand.

**Check:** no reports left in the first two groups, 2.13 compiles, and the results of step 1 are unchanged. These commits can go to main without the later steps.

## 3. Compile on Scala 3

Compile through every phase, with Scala 3's default rules. Don't use `-source:3.0-migration`: an import can lose to a class of the same name in the enclosing package, so code can compile there and mean something else (`probes/obt/repros`).

Fix syntax errors before reading any others. One of them stops the parser before the entity plugin runs, and every member that the plugin adds is then reported as missing: in the buildtool, 294 errors became 38. Errors arrive in waves, because later phases only run when earlier ones pass. For each error, ask first why step 2 didn't report it:

- The lint exists but was missed: fix step 2.
- A lint could find it: fix the code, and add the lint before the next module.
- Only Scala 3 can tell: fix the code and record the cause.

Prefer one source that both compilers accept. Use `scala-2.13/` and `scala-3/` folders only when there is no such source, and keep the public signatures the same in both.

**Check:** both compilers finish, `LinkCheck` finds no broken references, and 2.13 still gives the results of step 1.

## 4. Compare behaviour

Do this as soon as step 3 passes. A module without compile errors can still fail to start: `app` of the buildtool did so four times.

For modules with nodes, first load every class with the agent and look for errors that it prints. That takes seconds (`probes/obt/load_app.py`) and finds methods that the test doesn't reach.

Run the tests of step 1 on Scala 3 and compare the results with those of 2.13. For modules with entities, also compare the property infos (`InfoCheck`).

Every difference gets a cause. Fix it, or list it as accepted with the reason. A difference that compiled silently also needs a lint, or an entry in [LINTS.md](LINTS.md) that says why it can't have one.

**Check:** no unexplained differences.

## 5. Keep it that way

Add the module to the list that must compile on both, and turn its lints from warnings into errors. Record the counts of each step, so the estimate for the next module rests on data.

**Check:** the build fails if someone adds a construct that step 2 removed.
