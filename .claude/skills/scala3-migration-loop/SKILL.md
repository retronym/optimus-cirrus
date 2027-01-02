---
name: scala3-migration-loop
description: Run and supervise the Scala 3 migration loop over many modules - start a batch, sort what it escalates, find shared causes and report progress. Use when asked to continue, check or report on the module-by-module migration.
---

# Supervise the migration loop

`scala3-migration/loop/loop.py` hands out the work and judges it. Your job is what a program can't do: read what got stuck, find what the cases have in common, and put decisions to people. `scala3-migration/LOOP.md` has the reasons.

## A round

1. `python3 loop.py CONFIG status`. Work on escalations and open reviews before starting new modules.
2. Sort the escalations by cause, not by module.
   - **Same cause in several modules**: one fault in the gates, the plugin, a macro or a dependency. Fix that, or report it, then `retry` them all.
   - **A question**: answer it only if the code or a recorded decision already does. Otherwise put it to a person, with your recommendation.
   - **No progress**: use the skill `scala3-explain-difference` on it.
   - **Guard**: never retry unchanged. Find out why the worker needed the forbidden edit. Often the gate is wrong.
3. Collect the `Lint:` lines of the commits since the last round. Hand each cause to the skill `scala3-new-lint`, and run the result over all modules before starting more of them.
4. Give each change in review to the agent `scala3-reviewer`, then to the owner of the module.
5. `python3 loop.py CONFIG run --max N`. Start with N at 3 and raise it only while reviews keep up.
6. Report: modules by stage, escalations by cause, decisions needed, and what changed in the lints.

## Stop, and say so

- A difference in behaviour is found after a module passed. The gates missed something, so fix them and judge every finished module again before porting another.
- The same cause escalates in three modules. The loop pauses that stage by itself.
- More than a third of a batch escalates. The next lint or decision is worth more than the next batch.

## Not yours to do

Merging, accepting a difference, deciding a kind of report, editing a gate to let something through, and anything outside this repository. Prepare them and ask.
