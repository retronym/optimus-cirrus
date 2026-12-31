---
name: scala3-explain-difference
description: Find out why 2.13 and Scala 3 give different results for the same source - a recorded result, a resolved implicit or overload, a node or a stored name - and decide what to do about it. Use for each difference the migration gates report.
---

# Explain a difference between the compilers

A difference is finished when it has a cause. "The new output looks fine too" is not a cause.

1. **Find the place.** Start from the first line that differs. `scala3-migration/probes/implicits` lists the implicits, overloads and number conversions that the two compilers resolved differently, by file and line. `probes/core3/InfoCheck.java` compares the property infos of entities, and `LinkCheck.java` finds calls that fail when run.
2. **Make it small.** Reduce it to a file of a few lines without the platform, and compile that with both compilers. If the difference disappears, the cause is in the platform, a macro or the entity plugin, so add those back one at a time.
3. **Vary one thing.** Try `-source:3.0-migration` against `-source:3.9`, and `-Xsource:3-cross` on 2.13. Print the typed trees with `-Xprint:typer` on both.
4. **Name the kind.**

| Kind | Do |
|---|---|
| Documented change of the language | Fix the code so that both give the 2.13 result. Cite the page |
| Compiler bug | Keep the small file as a repro under `probes/`. Work around it. A person decides whether to report it |
| Macro or entity plugin differs | Stop: this is a fault of the port, not of the module. Report it, because it affects other modules |
| The code relied on something unspecified, such as the order of members or a generated name | Remove the reliance, on 2.13 |
| Equal in meaning, such as another member name for the same implementation | Propose it as accepted, with the reason. A person adds it to the list |

5. **Look for the rest.** The same cause is probably in other modules. If a tool could find it on 2.13, hand it to the skill `scala3-new-lint`.

Report the cause in one sentence, the small file, the kind, the fix, and how sure you are. If you could not reduce it, say what you tried.
