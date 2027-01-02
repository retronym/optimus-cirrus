# Porting the monorepo with an agentic loop

The spike ported modules one at a time, with a person or an agent following a process. The monorepo has too many for that. This is a proposal for running the same process over all of them, with agents making the edits. [loop/](loop) has a working version of the driver, and `.claude/skills` has the instructions for the agents.

## The problem

An agent can make most of the edits: they are small, and nearly all of them also work on 2.13. In the buildtool, 43 of 487 files changed. Judging the result is the hard part. The costly mistakes compile without a warning and behave differently, and an agent that is asked for a green build has easy ways to get one, such as casting, switching off a warning or changing the expected result.

So the design has one rule: **whoever makes an edit does not decide whether it is right**. Both compilers, the recorded results and the comparison of what each compiler resolved decide, and people decide what those can't.

## Three loops

| Loop | Repeats for | Run by | Ends when |
|---|---|---|---|
| Module | One stage of one module: run the gate, give its output to an agent, run the gate again | `loop.py` | The gate passes, or a person is needed |
| Codebase | All modules, in dependency order where that matters | `loop.py`, supervised by an agent | Every module passes every stage |
| Learning | Each new cause: explain it, write a lint and if possible a rewrite, run it over everything | An agent, with people deciding what to fix | A new module shows no new causes |

The learning loop is the one that makes the rest affordable. A cause fixed by an agent costs a run and a review in each module. A cause fixed by a rewrite costs one review.

## Stages

| Stage | Order | The gate | Supplied by the spike |
|---|---|---|---|
| Pin | Any | Tests on 2.13 record what the module does today, and two runs agree | The buildtool's recorded results, `probes/names` |
| Lint | Any | No report left of a kind that people decided to fix | 19 lints in `probes/lints`, `loop/kinds.py` |
| Compile | After its dependencies | Both compilers accept the source, through every phase | Entity plugin and macros for Scala 3 |
| Compare | After its dependencies | Same recorded results, and no new pattern of difference in what each compiler resolved | `probes/implicits`, `InfoCheck`, `LinkCheck` |

Pin and lint need no Scala 3 and no order. They can start in the whole monorepo at once, and their changes ship on 2.13. That is most of the work, and it is worth having even if the migration stops.

Each stage also runs the gates of the stages before it, so a fix for Scala 3 that changes 2.13 is caught.

## Decisions behind the design

- **The driver is a program, not an agent.** Choosing the next module, counting attempts and recording results have right answers. It gives the same ones every time, and costs no tokens.
- **The gate runs before the agent.** Modules that already pass cost nothing. `core` of the buildtool needed no edits at all.
- **State comes from the sources.** A result is stored with the hash of the module and the gates it was made with. If either changes, the module is judged again. That handles the drift of a codebase that people keep working on, and a lost state directory loses nothing.
- **Agents can't touch what judges them.** `guard.py` stops a change to tests, recorded results, lists of accepted differences, the gates or other modules, and also `???`, silenced warnings and large deletions. Casts and code for one compiler are allowed, but listed for the reviewer.
- **Decisions are made once for each kind.** The lint gate fails on a kind of report that nobody has decided about. In the buildtool, 648 reports about `Serializable` needed one decision.
- **Being stuck is a normal result.** The loop stops a module when an attempt changes nothing about the errors, after four attempts, or when the agent asks a question. If three modules stop for the same cause, it stops the stage: that is usually one fault in the plugin or a macro. The buildtool exposed three in the Scala 3 entity plugin.
- **Reviews set the pace.** The loop hands out no work while too many changes wait for review. More agents don't help then; more rewrites do.

## Who does what

| | Decides | Does |
|---|---|---|
| Program | Whether a gate passes, what is ready, when to stop | Compiles, tests, compares, merges after approval |
| Agent | How to fix one failure | Edits, reductions of a difference to a few lines, new lints, a first review |
| Module owner | Whether a change is right for the module | Reviews |
| Migration team | Which kinds to fix, which differences to accept, when to change a gate | Macros, the entity plugin, stored data, anything the loop escalates |

Not for the loop: porting macros, the entity plugin, a change to what is stored, and the choice of APIs such as the one for reflection. Each affects many modules, and a gate for one module can't judge it. They come first.

## Order of work

1. **Prepare.** Finish what every module depends on: the plugin, the shared macros, building Scala 3 modules with OBT, and gates that run in CI. Count, as in the first month of [HANDOVER.md](HANDOVER.md).
2. **Ten modules, with people reading everything.** Choose different ones: entities, queries, a macro, an application. Look for faults in the gates, not for speed. Break some modules on purpose and check that the gates notice.
3. **Pin and lint everywhere**, one kind at a time, through rewrites where possible.
4. **Compile and compare, in dependency order.** Raise the number of modules at once while escalations fall and reviews keep up.
5. **Keep it.** A module that passes joins the list that CI builds on both compilers, and its lints become errors.

## What to measure

- **Differences found after a module passed.** The most important number, and it should be zero. Each one means that a gate is missing: stop, add it, and judge all finished modules again.
- **New causes in each batch.** It should fall. If it doesn't, the modules are more different from each other than hoped, and an estimate from the first ones is worthless.
- **Escalations by cause**, and how long they wait for a person.
- **Edits made by rewrites against edits made by agents.**
- **Cost and review time for each module.** These give the first forecast based on data.

## What was tried

Two agents each ported one module of the buildtool by the skill `scala3-port-module`, from a copy without the finished port: `format`, with 14,057 lines, and `runconf`, with 4,110. Both passed all four stages, checked afterwards by running the gates and the guard again. All 999 lines that their tests record are the same on both compilers.

| Module | Files changed | Attempts that failed a gate | Time |
|---|---|---|---|
| `format` | 6 of 110 | 1 at lint, 1 at compile | 5 minutes |
| `runconf` | 2 of 38 | 1 at lint, 1 at compare | 3 minutes |

The edits for `runconf` are identical to those made in the first port, and those for `format` differ only in details. The compare gate did its job in `runconf`: the module compiled at once, and then one recorded line differed.

A third agent reviewed `format` by the instructions in `scala3-reviewer.md`. It found one change that the gates had not: a misspelled C++ flag fails with another exception than before, on 2.13 too, and on one kind of file system with an error that `NonFatal` doesn't catch. The recorded results contain no such flag. So pinned tests need invalid input, and the review can't be left out.

It was an easy case. The modules have no entities, queries or macros, and several rows of LINTS.md were written after porting this very code. An agent had the causes in front of it, as it would for the second module of a kind but not for the first.

`loop.py` has run with a scripted worker, both on the toy repository and on the three buildtool modules with the real compilers and edits from the first port. It has not started real agents: in the trial the agents ran the gates through it themselves. The worker command in `obt.json` is therefore untested. The gates of the buildtool don't include `probes/implicits`, which runs over all modules at once.

## What it doesn't solve

- **Tests are the limit.** The comparison of resolved code covers every line, but not evaluation order, initialisation, reflection or macros. Where the pinned results don't reach, a difference stays hidden. Modules without tests need them first, and the gate insists on that.
- **A gate judges one module.** Differences between two processes, stored data and load need tests of their own.
- **OBT should supply the hash.** `loop.py` uses the module's own sources. A change in a dependency can also change its behaviour, and the build tool already knows about that.
- **Merging.** The driver leaves a branch for each change. Opening pull requests, finding owners and running gates on the build farm belong to the monorepo's own systems.

## Using it

`loop/test.sh` checks the driver's decisions on a toy repository in a few seconds, without a compiler or an agent. `loop/obt.json` is the configuration for three modules of the buildtool. It needs PR 4, which has `probes/obt`. `status`, `run`, `check` and `retry` are described at the top of `loop/loop.py`.

| File | Purpose |
|---|---|
| `loop/loop.py` | Picks the work, runs gates, calls the worker, records and stops |
| `loop/guard.py` | Finds changes that would pass a gate without porting the module |
| `loop/kinds.py`, `loop/obt-kinds.txt` | The lint gate, and one decision for each kind of report |
| `loop/obt.json`, `loop/obt-gate.sh` | Example configuration and its gates |
| `.claude/skills/scala3-port-module` | The worker: one stage of one module |
| `.claude/skills/scala3-explain-difference` | Finds the cause of a difference between the compilers |
| `.claude/skills/scala3-new-lint` | Turns a cause into a lint and a rewrite |
| `.claude/skills/scala3-migration-loop` | The supervisor: sorts escalations and reports |
| `.claude/agents/scala3-reviewer.md` | Reviews a change without seeing the author's reasons |
