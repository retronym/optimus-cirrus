---
name: scala3-new-lint
description: Turn a cause that porting one module exposed into a 2.13 lint, with a rewrite where possible, and count it across the codebase. Use when a commit has a "Lint:" line, or when the same fix was made by hand in a second module.
---

# Make the next module cheaper

One module's surprise is usually in hundreds of others. A lint finds it on 2.13, before Scala 3 is involved, and a rewrite fixes it without an agent.

1. **Check that nothing reports it already**: the table in `scala3-migration/LINTS.md`, `-Xsource:3`, `-Xsource:3-cross`, `-Xlint` and `-Wnumeric-widen`.
2. **Add examples first**, to `scala3-migration/probes/lints/examples/Lints.scala`: lines that must be reported, marked with the number of the lint, and similar lines that must not be.
3. **Write the lint** in `probes/lints/plugin`. Match on types and symbols, not on text. Give it a message that says what goes wrong on Scala 3 and what to write instead.
4. **Add a quick fix** if one edit is right for every place. Otherwise say in the message why it needs thought. Add the case to `probes/lints/rewrite`, which checks that 2.13 behaves the same after the fix and that Scala 3 agrees.
5. **Run `probes/lints/run.sh`**, then run the lint over every module and count. Read a sample of the hits. Report false ones, and restrict the lint if they are common.
6. **Add a row to `LINTS.md`**: construct, effect, lint, count, fix.
7. **Ask for a decision** on the kind: fix or leave, with the count, a typical hit and a recommendation. People write the answer in the list of kinds. Don't add it yourself.

Behaviour that no lint can see also gets a row, saying so. Then a test has to cover it.
