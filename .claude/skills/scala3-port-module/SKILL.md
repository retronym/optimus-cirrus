---
name: scala3-port-module
description: Take one module through one stage of the Scala 3 migration (pin, lint, compile or compare). Use when the migration loop hands you a task file, or when asked to make a single module compile and behave the same on 2.13 and Scala 3.
---

# Port one stage of one module

You get one module, one stage and the output of the gate that fails. Make the gate pass with an edit that a reviewer would accept, commit, and stop. `scala3-migration/loop/loop.py` runs the gate again after you, so your own report of success counts for nothing.

## Start

1. Read the task file named in the argument. It holds the module, its paths, the stage, the attempt and the output of the gate. The whole log is in `log`. The lint log beside it, under `lint/`, also has the kinds of report that people chose to leave.
2. If `attempt` is above 1, read `git log -p <start>..HEAD` first. The last idea did not work, so don't repeat it.
3. Look up each message in `scala3-migration/LINTS.md`. Most known causes have a fix there.

## What each stage asks for

| Stage | Make this true | Usual work |
|---|---|---|
| `pin` | Tests record what the module does on 2.13 today, before any edit | Few tests that push real input through the whole module and write the results to a file. Include invalid input: errors change more easily than results. For an application, start from its real `main`. The source under test stays as it is |
| `lint` | No report is left of the kinds that people decided to fix | One commit for each kind. Take the quick fix where there is one |
| `compile` | Both compilers accept the same source | Fix syntax errors first: one of them stops the parser before the entity plugin runs, and then hundreds of members seem to be missing |
| `compare` | Both builds record the same results | Find the cause of each difference before editing. The gate also lists the lint reports that people chose to leave: check those and `LINTS.md` first. If neither explains it, use the skill `scala3-explain-difference` |

A gate also runs those of the stages before it, so `compare` tests 2.13 again too.

## Rules

- Prefer one source that both compilers accept. Use `scala-2.13/` and `scala-3/` folders only when there is none, and keep the public signatures equal.
- Behaviour on 2.13 stays as it is. If an edit would improve something else, leave it out.
- Edit only the paths of your module. Never edit tests, recorded results, lists of accepted differences, gates or the build configuration, except new tests in the `pin` stage. The loop rejects such changes.
- Never silence a check: no `???`, `@nowarn`, `-Wconf`, skipped test or `-source:3.0-migration`.
- A cast, a catch-all or a new explicit type can hide a change in meaning. Where one is right, say why in the commit message.
- Where two implicits fit, name the one that 2.13 chose. `probes/implicits` shows which one that is.

## Ask instead of guessing

Write the question to `question.md` beside the task file and stop, without committing, if:

- the fix needs a change in another module, a macro, the entity plugin, or a signature that code outside the module can see. Widening a constructor to the visibility its class already has is fine;
- a recorded result would have to change;
- two fixes behave differently, and nothing in the code says which is meant.

Give the file and line, what each compiler does, the options and which you would pick. One precise question is a good outcome.

## Finish

Commit everything, in one commit for each cause. The message says what was wrong and what the change does, in a sentence or two. If a linter could have found the problem on 2.13 and none did, not even as a kind that is left alone, add a line `Lint: <what to look for>` to the message. The learning step collects those lines.
