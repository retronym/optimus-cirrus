# Writes items.json and links.json, the linked findings the dashboard draws. Edit the entries here, then run it. It stops on a broken link.
# Every entry: id, title, then keyword fields. "to" lists what it leads to: evidence > finding > risk > work.
import json, os
os.chdir(os.path.dirname(os.path.abspath(__file__)))
items, links = [], []
def add(kind, id, area, title, text, to="", **f):
    items.append(dict(id=id, kind=kind, area=area, title=title, text=text, state=f.pop("state", ""), result=f.pop("result", ""), limits=f.pop("limits", ""),
                      command=f.pop("command", ""), url=f.pop("url", ""), data=f.pop("data", ""), impact=f.pop("impact", None), likelihood=f.pop("likelihood", None), phase=f.pop("phase", None)))
    assert not f, f
    links.extend(dict(source=id, target=t) for t in to.split())
def E(*a, **k): add("evidence", *a, **k)
def F(*a, **k): add("finding", *a, **k)
def R(*a, **k): add("risk", *a, **k)
def W(*a, **k): add("work", *a, **k)
def D(*a, **k): add("decision", *a, **k)
N, Q, T, S, B, Z, I = "Nodes and entities", "Queries", "Reflection", "Source code", "Behaviour", "Build", "IDE and language"

# ---- evidence
E("plugin", N, "Entity plugin on released compilers", "A small standard plugin adds the Entity parent, companion, property infos and node stubs. It is tested on parameters, defaults, overloads, type parameters, overrides, traits, companions, separate compilation and pipelining.",
  "f-plugin f-pretyper f-inline-node", result="Passes on 3.9.0 and 3.10.1", limits="No stored or F-bounded entities. The interactive compiler check runs on 3.9.0 only. Scala 3.3.7 lacks the plugin entry point it uses.", command="bash probes/plugin/run.sh 3.10.1")
E("simplecalcs", N, "SimpleCalcs.scala, unchanged", "A real example entity compiled by both compilers, run under the real loom agent on a core built by 2.13.",
  "f-entity f-tweak213", result="25 of 25 results match", limits="One entity, on a core built by 2.13; the core probe repeats it on Scala 3. No nested, stored or object entities.", command="bash probes/simplecalcs/run.sh")
E("objects", N, "Entity objects and overridden nodes", "Entity objects, and entity classes that override nodes, compiled by each compiler on its own core. Compares values, tweaks, caching, concurrency and property lists.",
  "f-entityobject f-links", result="32 of 32 match", limits="No node vals in entity objects. The nested probe covers entities inside classes.", command="bash probes/objects/run.sh")
E("nested", N, "Entities inside classes, and tweak handlers", "Entities in classes, traits, case classes and package objects, used from another compilation, and methods that replace a tweak of one node by tweaks of others. Compares values, tweaks, equality, property lists, the metadata file and compile errors.",
  "f-nested f-handlertypes f-links", result="55 of 55 results and 57 of 57 property infos match", limits="No @backed vals with tweak handlers. Stored entities and events inside classes are errors, as on 2.13.", command="bash probes/nested/run.sh")
E("loom", N, "Loom nodes from both compilers", "The same nodes compiled by 2.13 with the real plugin, and by Scala 3 with hand-written metadata, under the real agent. A second script adds tweaks, async nodes, lambda serialization and virtual threads.",
  "f-loom f-loombugs", result="14 of 14 results match", limits="No stored values, and no serialization between processes.", command="bash probes/loom/run.sh")
E("stored", N, "Stored entities and embeddables", "The repo's own naming tests, unchanged, on classes built by Scala 3, checked against the golden files from 2.13. A second program compares property flags, stored values, equality and embeddable tags.",
  "f-stored f-inferred f-storednames", result="194 of 198 names and 10 of 10 results match", limits="Metadata files are only right for a full compile.", command="bash probes/stored/run.sh")
E("platformfull", N, "All of dal, platform and profiler", "Eight modules, 129,000 lines, through every Scala 3 phase with tree checking. Then every property info in the class files is compared with 2.13, and every reference checked.",
  "f-dalbuild f-siflag f-deadcode f-export f-toolbox f-valuecompanion", result="All eight compile; 206 of 208 property infos match", limits="9,776 lines that need sources the public export lacks are cut from both builds, mostly protobuf conversions.", command="bash probes/platform-full/run.sh")
E("dalroundtrip", N, "Entities written to and read from a DAL", "The real resolver, picklers and serializers, against a small in-memory server. Entities with references, collections, embeddables, keys and indexes, plus events, copies and DAL.modify.",
  "f-dal f-siflag f-valuecompanion", result="66 of 66 results match", limits="The server answers only the commands the test needs, and nothing passes through protobuf. Few queries are run.", command="bash probes/platform-full/run.sh")
E("examples", S, "The example programs and a talk", "examples_platform and the talk's build tool, 61 files, compiled by both compilers with tree checking. 49 programs then run on each build, in 46 runs against an in-memory DAL, and what they print is compared.",
  "f-examples f-delayedinit f-display f-rows f-implicits f-agentvars", result="45 of 46 runs print the same; 125 of 125 property infos match", limits="Three of the 45 stop with the same error on both builds. The talk runs on a stand-in for the reactive module, which the public export lacks. The Optconf and PGO tools are only compiled.", command="bash probes/examples/run.sh")
E("platform3", N, "Real dal and platform code", "276 files (26,610 lines) from the dal, platform and profiler modules, taken through every Scala 3 phase. ScenarioMap is then driven from UI handlers on a dependency tracker, on both builds.",
  "f-export f-package f-always f-using", result="All compile; 12 of 12 results match", limits="About a third of those modules: the files that 2.13 can compile without internal sources. Only ScenarioMap is run. No files that define macros.", command="bash probes/platform3/run.sh")
E("priql", Q, "61 queries through both macros", "One unchanged query file. 2.13 uses the repo's own reifier. Scala 3 uses 323 lines of quotes.",
  "f-priql f-silent f-rows", result="58 trees and 61 results match", limits="Runs on cut-down runtime classes; the priql probe repeats the queries on the real module.", command="bash probes/priql/run3.sh")
E("priql3", Q, "priql built and run by Scala 3", "All 170 files of the real module, on the Scala 3 core, with the prototype entity plugin and the query macros ported onto the real Query. 126 queries then run on both builds, under the loom agent.",
  "f-priql3 f-pivot f-priql f-isabstract f-addmember f-interp f-override w-modules", result="126 of 126 results match, 122 trees identical", limits="Three of the 126 throw the same exception on both. No DAL binders, @reified, or entities as a pivot source.", command="bash probes/priql3/build.sh && bash probes/priql3/run.sh")
E("priql3nodes", Q, "Queries whose lambdas call nodes", "15 queries on the real priql, built by each compiler. Checks which lambdas became nodes, whether rows run at the same time, and the results.",
  "f-variants f-agentskip", result="15 of 15 match", limits="Small in-memory queries, and one level of concurrency.", command="bash probes/priql3/run-nodes.sh")
E("variants", Q, "Node versions of query methods", "Two ways to pick the async node version of map, filter and so on: a plugin phase after inlining, or the macro itself.",
  "f-variants", result="Phase 13 of 14, macro 11 of 14", command="bash probes/priql/run-variants.sh")
E("corpus", S, "Compiling the real modules", "Ten modules typechecked by Scala 3.9.0 in migration mode, against dependencies built by 2.13. Then again with two ported macros and one corrected alias.",
  "f-macros f-alias f-export f-later", result="892 errors fall to 278 in four modules", limits="Stops before later compiler phases. dal, platform and above need sources the public export lacks.", command="bash probes/corpus/check3.sh", data="modules")
E("macros", S, "TypeInfo and small macros", "Scala 3 versions of TypeInfo, Logger and SourceLocation compared with the 2.13 originals.",
  "f-macros", result="TypeInfo matches in 56 of 64 cases", limits="The rest are the new { } rule, inferred common supertypes and one 2.13 bug.")
E("behaviour", B, "One program on both compilers", "Checks for code that compiles on both and prints something different.",
  "f-hash f-numeric f-implicit f-names f-serial", result="63 checks", limits="Small cases, not real applications.", command="bash probes/behaviour/run.sh")
E("lints", S, "11 new lints on nine modules", "A 2.13 compiler plugin that finds problem constructs, plus quick fixes run on an example file.",
  "f-lints f-numeric f-implicit f-serial", result="1,160 classes lack a serial version ID", limits="The fixes have not been applied to the repo. No count exists for the monorepo.", command="bash probes/lints/run.sh", data="lints")
E("features", S, "Each syntax on each compiler", "A snippet of every candidate feature compiled on 2.13, on 2.13 with -Xsource:3-cross, and on 3.9.0.",
  "f-common", result="11 features usable in shared code today", command="python3 probes/features/features.py", data="syntax")
E("guides", S, "Official migration guides", "Read for advice that applies here, with the warnings tested.",
  "f-cross f-reflect-crash", result="Cross-building fits large projects", url="https://docs.scala-lang.org/scala3/guides/migration/")
E("reflect", T, "Lookups from a runtime class", "The kinds of lookup used by picklers, JSON and the DAL schema, on classes from both compilers.",
  "f-reflect-crash f-reflect-wrong f-java f-jackson", result="Java reflection matches in every case", limits="Jackson and spray_json were tried on small classes.", command="bash probes/reflect/run-dynamic.sh")
E("names", T, "Names that are stored or sent", "Golden files of today's embeddable tags, field types, DAL entity names and query protobuf names.",
  "f-storednames", result="Some names change in an obvious port", limits="The tests have not run under OBT.", command="bash probes/names/run.sh")
E("facade", T, "Reflection shim on the DAL schema code", "The shim replaces scala-reflect's API and reads TASTy. Four files compile against it on both compilers. Their imports change, plus two lines Scala 3 rejects for other reasons.",
  "f-facade f-order f-toolbox", result="345 of 349 answers match 2.13, and 312 of 333 for other operations", limits="Four files; core's 14 compile in the core probe. Of 23 others, 15 use no operation the shim lacks, by a search of their source. No ToolBox. Class loaders that don't list their URLs are not handled.", command="bash probes/reflect-facade/run.sh", data="shim")
E("facade-scale", T, "Reflection shim on all of core", "Every class of core, built by 2.13, read by scala-reflect and by the shim.",
  "f-facade-cost f-order f-synthetic f-reflect-odd", result="2,646 of 2,747 classes identical", limits="Every difference has a known cause. Compares lists of members only, for classes built by 2.13.", command="bash probes/reflect-facade/run-scale.sh <work dir>")
E("race", T, "tasty-query under eight threads", "Eight threads query a fresh context over 4,837 classes, with the released library and with a three-line fix.",
  "f-race", result="Wrong in 72 of 1,204 rounds, 0 of 1,188 with the fix", limits="The fix is tested only by this program so far.", command="bash probes/reflect-facade/run-race.sh <work dir>")
E("zinc", Z, "Edits under Zinc, compared with clean builds", "72 small edits on Scala 3.10.1 with Zinc 1.13.1, plus 30 scripted tests already marked pending in the fork.",
  "f-zinc f-nodeedit f-macrojars", result="16 of 72 edits gave a wrong result", limits="Logger and PriQL were tested as reduced shapes. No real OBT run. The fork's fixes were not built.", command="bash probes/zinc/run.sh 3.10.1 2.13.18", data="gaps")
E("early", Z, "What downstream builds are keyed on", "The early output that OBT hashes, after edits that no other module can see.",
  "f-early", result="Body and comment edits change it on Scala 3", limits="The effect on OBT is read from its code, not run.", command="bash probes/zinc/early.sh")
E("determinism", Z, "Same files, different batches", "The same sources compiled in different orders, and one at a time against the rest.",
  "f-tasty", result="TASTy changes for 4 of 23 classes", limits="A small example on 3.9.0. The real module failed to compile, so it gave no result.", command="bash probes/determinism/run.sh")
E("ide", I, "IntelliJ's own code, and its issue list", "The Scala plugin's parser and decompiler run outside the IDE, with open issues as of December 2026.",
  "f-ide f-ideentity", result="Weakest on types the compiler computes", limits="Nothing was tried in a running IDE.", command="bash probes/ide/run.sh", data="policy")

E("core3", S, "core built and run by Scala 3", "All of core, Scala and Java, compiled by 3.9.0 through every phase from the repo's sources. Two programs then run on an all-2.13 stack and an all-Scala 3 one, with the shim in place of scala-reflect.",
  "f-core3 f-erasure f-classof f-later f-sig f-rtcheck f-entity f-facade f-comparable f-implicits f-compiletime", result="0 errors, 58 of 58 results match", limits="No DAL, distribution or stored entities, and OBT's own tests were not run. All 13 modules below core were built by Scala 3 too.", command="bash probes/core3/build.sh && bash probes/core3/run.sh")
# ---- findings
F("f-plugin", N, "Entities can be reshaped on a stock compiler", "A phase before typer adds what users can see. Phases after pickler add node stubs, and a late phase writes loom metadata once names are final.", "r-scope w-plugin", state="Works")
F("f-pretyper", N, "Phases before typer are undocumented", "The compiler allows them today, but nothing upstream promises it.", "r-pretyper", state="Limits")
F("f-inline-node", N, "Private nodes called from inline methods run one at a time", "They give the right result, but the agent does not yet recognise inline accessor names, so those calls lose concurrency.", "r-speed w-plugin", state="Limits")
F("f-entity", N, "A real entity runs on Scala 3", "Including tweaks, caching and concurrent nodes, with no source change.", "w-plugin", state="Works")
F("f-tweak213", N, "2.13 code can't tweak a Scala 3 entity", "Property infos are private fields there, so access fails at run time. The plugin would have to make them public.", "r-mixed w-plugin", state="Blocks")
F("f-loom", N, "Loom removes the need for the async transform", "Nodes are cached, run concurrently and are reordered the same way from either compiler. This is why the Scala 3 build can be loom-only.", "r-speed w-plugin", state="Works")
F("f-loombugs", N, "Two loom bugs exist on 2.13 today", "By-name tweaks and tweak handlers failed in loom mode on 2.13 too. Both are fixed on this branch, with the agent changes Scala 3 needs.", "w-agent", state="Works")
F("f-priql", Q, "Queries can be rebuilt from Scala 3 lambdas", "The runtime model, binders and lambda compiler stay. The three trees that differ come from how for loops are desugared.", "w-priql", state="Works")
F("f-priql3", Q, "All of priql runs on Scala 3", "Every class links, and 2.13 still builds the same sources after small edits in 11 files. Most query methods became one-line inline definitions, with a macro only for the lambda.", "w-priql w-modules", state="Works")
F("f-addmember", Q, "Macros can't add members to a user's class", "The 2.13 map macro gives new { } rows equality by value. The Scala 3 macro API can only add members to classes the macro creates, so the port uses compiler internals. The entity plugin could do it instead.", "r-pretyper w-priql", state="Limits")
F("f-pivot", Q, "Pivot tables work, but anonymous rows don't", "The macro returns a type with the data's columns as members, and is shorter than on 2.13. Rows a user builds with new { val year = ... } lose their members on Scala 3, and need a trait or an explicit type.", "w-priql r-syntax", state="Limits")
F("f-interp", Q, "2.13 can't rebuild a query that uses s\"...\"", "Asking for its tree throws NoClassDefFoundError: scala/<repeated>. In-memory queries never ask, but a DAL query would. Scala 3 handles it.", "w-warn", state="Limits")
F("f-override", N, "priql needs the entity plugin to compile", "Its classes implement abstract nodes, so the generated methods must exist. This found a bug in the prototype, now fixed: a node that implements a method without saying override.", "w-plugin", state="Works")
F("f-isabstract", T, "The shim answered one question wrongly without failing", "isAbstract was false for every method, which broke every proxy class priql generates. Fixed. Its test now compares the flags of 27,680 classes and members: 98% match, and none differ on isAbstract.", "r-reflect w-facade", state="Limits")
F("f-examples", S, "Code written like user code needs few edits", "Of 61 files, two needed an edit that 2.13 accepts and seven needed names for new { } query rows. The other errors came from two gaps in the ported macros and an implicit member of OptimusApp, all fixed.", "w-lints w-modules w-macros", state="Works")
F("f-delayedinit", B, "Scala 3 ignores DelayedInit without a warning", "LegacyOptimusApp relies on it, so the body of such an app would run before its command line is parsed. A phase in the Scala 3 plugin restores the 2.13 order. Rewriting to OptimusApp with run() is the lasting fix.", "r-behaviour w-lints w-plugin", state="Works", data="lints")
F("f-display", B, "Query.display prints no columns", "Its implicit is a contravariant type class. Scala 3 infers Any as the row type where 2.13 infers the row, and reports nothing. Not fixed; -Xsource:3-cross doesn't find it either.", "r-behaviour w-lints w-priql", state="Limits", data="lints")
F("f-agentvars", N, "The loom agent could break a 2.13 class", "It wrote a local variable with a negative range, and the JVM then rejects the class. One of the examples failed to load. Fixed on this branch.", "w-plugin", state="Works")
F("f-silent", Q, "A query that isn't rebuilt fails silently", "It still gives the right answer, but the filter runs on the client. One of the 61 queries is rebuilt by 2.13 and not by Scala 3.", "r-slowquery w-warn", state="Limits")
F("f-rows", Q, "new { } rows can keep working", "They need transparent inline methods, and an implicit that allows structural selection wherever optimus.platform._ is imported. The examples got named row types instead: 18 lines in seven files.", "r-ide w-priql", state="Limits")
F("f-entityobject", N, "Entity objects work too", "The plugin gives them their own property infos and creates those first, so code in the object can call its nodes while it initialises. About 35 lines on top of entity classes.", "w-plugin", state="Works")
F("f-dal", N, "Entities survive the DAL", "What is stored is the same as on 2.13. So are the requests sent, when references load, lookups by key and index, and what copyUnique and DAL.modify produce.", "w-plugin r-mixed w-equiv", state="Works")
F("f-siflag", N, "A lost flag would have split the cache", "The plugin ignored @scenarioIndependent, so about 100 nodes would have been cached once per scenario. Every earlier test passed. It showed up as two copies of one entity. Comparing the property infos of both builds takes seconds and finds all such cases.", "r-behaviour r-scope w-equiv", state="Limits")
F("f-deadcode", N, "The loom compiler rejected Scala 3 methods", "Scala 3 leaves in code that can't be reached, such as what follows a call that never returns. The loom compiler printed an error and left the method unoptimised. It now drops such code first.", "r-speed w-agent", state="Works")
F("f-nested", N, "Entities inside classes need shared property infos", "Each outer instance has its own companion for the entity, but a property tweak has to reach the entities of all of them. So the plugin puts the infos in the outermost companion, as 2.13 does, before types are known. The outer instance also has to count in equality, even where Scala 3 would drop the reference to it.", "w-plugin", state="Works")
F("f-handlertypes", N, "Loom mode on 2.13 accepted wrong tweak handler types", "Such a handler compiled and then failed with NoSuchMethodError. The 2.13 and Scala 3 plugins now report it at compile time, and a unit test covers 2.13. Loom needs Seq[Tweak] exactly, so a handler that returns List[Tweak] works without loom but has to change before its module moves.", "w-plugin w-lints r-behaviour", state="Works")
F("f-links", N, "A gap in the plugin can give wrong numbers without an error", "2.13 links the property of an overriding node to the ones it overrides. With the links left out, a tweak of the property in the parent class skips the subclass and nothing fails. Each phase of the 2.13 plugin needs a test that compares results.", "r-scope r-behaviour w-plugin", state="Limits")
F("f-agentskip", N, "The loom agent can skip a class and carry on", "The prototype plugin made no counterparts for @async methods. The agent logged an error for each class with one, left it untransformed, and the program kept running. The plugin is fixed, and the test scripts now fail on that message.", "r-speed w-agent w-plugin", state="Limits")
F("f-variants", Q, "Node versions are best picked after inlining", "On 2.13 the entity plugin does this after the macro expands. A plugin phase covers more cases than the macro can, and on the real module it makes the same lambdas nodes as 2.13 does.", "w-priql", state="Works")
F("f-macros", S, "Two macros cause most compile errors", "Porting Logger and SourceLocation took about 120 lines. Of the 221 errors that left in core, 179 were in files that define macros or use reflection. All are now cleared.", "r-usermacros w-macros", state="Works", data="modules")
F("f-core3", S, "core runs on Scala 3", "Shim, ported macros, entity plugin and loom agent work together. core needed small changes in 16 files, and 2.13 still builds it.", "w-modules w-macros w-plugin", state="Works", data="modules")
F("f-erasure", B, "The two compilers can disagree on a method's signature", "2.13 and Scala 3 erase A with B differently. A call from Scala 3 code into a 2.13 jar then compiles and fails when run. A link check over the class files finds these; core had one method, called from 29 places.", "r-mixed w-modules w-linkcheck", state="Limits")
F("f-classof", T, "One leftover class constant broke error handling", "RTListStatic named a scala-reflect exception with classOf. With scala-reflect gone, the first node to fail broke all error recovery. Fixed here by using the name.", "r-reflect w-linkcheck", state="Limits")
F("f-sig", S, "Scala 3 can write a class file javac rejects", "A method that takes a value class with a wildcard argument gets an undeclared type variable in its signature. 3.10.1 does the same. core avoids it with a type parameter, and a separate session is fixing the compiler.", "w-sig", state="Limits")
F("f-comparable", S, "Value classes can't extend Comparable directly", "A compiler bug in 3.9, only for Comparable: 2.13 accepts it. Extending Ordered or a universal trait works on both. Lint 20412 finds it.", "w-lints", state="Limits", data="lints")
F("f-implicits", S, "Implicits without a written type caused most errors below core", "Nearly all of spray_json's 100 errors came from them. -Xsource:3 finds each one and has a quick fix.", "w-lints", state="Works")
F("f-compiletime", S, "Compiler-only code sits in production modules", "The alarm catalogue, the staging plugin and the REPL are in modules that production code depends on, and pull scala-compiler onto its class path.", "w-modules", state="Limits")
F("f-rtcheck", S, "The exception check on recover is not ported", "2.13 rejects handlers for exceptions that are not referentially transparent (error 71002). The Scala 3 macro accepts them.", "w-macros", state="Limits")
F("f-alias", S, "One type alias breaks 154 files", "IterableLike in scala_compat passes Any where a type constructor is expected. A one-line replacement compiles on both.", "w-lints", state="Works")
F("f-export", S, "Some code can only be measured in the monorepo", "9,776 of 129,000 lines in the dal, platform and profiler modules need generated or internal sources that the public export lacks.", "r-unmeasured w-inventory", state="Limits")
F("f-dalbuild", S, "dal, platform and profiler compile", "It took edits to 46 files, which 2.13 accepts, and Scala 3 versions of 25 files, mostly macros.", "w-modules w-macros", state="Works")
F("f-valuecompanion", B, "Creating a value class now initialises its companion", "Host(\"x\") is a plain new on 2.13. Scala 3 calls the companion object, whose fields may read configuration. If that fails, code that never used them breaks.", "r-behaviour w-lints", state="Limits")
F("f-later", S, "Later compiler phases hold more errors", "collections typechecks cleanly, then fails because a class overrides a var from a trait. core had three more classes with override or erasure clashes, and one that javac rejected.", "r-unmeasured w-modules", state="Limits")
F("f-stored", N, "Stored entities keep their names", "The Scala 3 plugin now describes stored values and embeddables, and writes the files that list them. All names that are stored or sent match 2.13, apart from two inferred types.", "w-plugin w-golden r-mixed", state="Works")
F("f-inferred", S, "Scala 3 infers some types without Product", "if (c) Tree.Empty else Tree.Node(l, r) is Product with Tree with Serializable on 2.13, and Tree on Scala 3. The name recorded for the type changes. Writing the type fixes it.", "w-lints r-behaviour", state="Limits", data="lints")
F("f-package", N, "Tweaks failed through import optimus.platform._", "The prototype plugin looked for its replacement method in the package rather than its package object. All real code imports it this way, and no earlier probe did. Fixed.", "w-plugin", state="Works")
F("f-always", N, "Some methods only exist in a node version", "mapValues, filterKeys and groupBy on ScenarioMap throw when called unless the plugin picks the version that takes a node function. The phase written for queries now handles them.", "w-plugin", state="Works")
F("f-using", S, "An argument named using stops the whole build", "It is a syntax error on Scala 3, as in Jackson's @JsonSerialize(using = ...), and -Xsource:3 doesn't report it. The parser stops before the plugin runs, so other files show misleading errors. Backticks work on both. Lint 20413 finds it.", "w-lints", state="Limits", data="lints")
F("f-lints", S, "2.13 already reports most code that won't compile", "The gaps are mostly in code that compiles and behaves differently. Thirteen new lints cover those.", "w-lints", state="Works", data="lints")
F("f-common", S, "A useful common syntax exists", "With -Xsource:3-cross, 2.13 accepts much of the new import, wildcard and type syntax. Enums, extensions, givens and using parameters need Scala 3 or a backport.", "r-syntax w-lints", state="Works", data="syntax")
F("f-cross", Z, "Shared modules must be built twice", "2.13 reads Scala 3 output only up to 3.7, so a 2.13 module can't depend on a 3.9 one.", "r-libs w-obt", state="Limits")
F("f-hash", B, "Hash order did not change", "Hash codes, hash iteration order, initialization order and class names match. The most expensive part of the move to 2.13 does not repeat in these checks.", "", state="Works")
F("f-numeric", B, "Mixed numbers keep their own types", "List(1, 2.0) and if (c) i else d no longer convert the Int, so output and overloads can change.", "r-behaviour w-lints", state="Limits")
F("f-implicit", B, "A different implicit can be chosen", "Scala 3 picks the most specific contravariant instance, 2.13 the most general. About 297,000 references in nine modules showed no difference.", "r-behaviour w-lints w-equiv", state="Limits")
F("f-names", B, "Generated names and member order differ", "Lambda names, lazy val fields, and the order Java reflection returns members.", "r-behaviour w-lints", state="Limits")
F("f-serial", B, "Computed serialization IDs differ", "The two builds can't read each other's data for classes with no explicit ID. The lint can't tell which classes are ever serialized.", "r-mixed w-lints", state="Limits")
F("f-reflect-crash", T, "scala-reflect crashes on the current library", "It fails on first use from Scala 3.8 on, even for classes built by 2.13. No Optimus process can start on that library until it is gone.", "r-reflect w-descriptor", state="Blocks")
F("f-reflect-wrong", T, "On the older library it gives wrong answers", "Wrong primary constructor, different enum order, and empty sealed children and annotations, with no error.", "r-reflect w-descriptor", state="Blocks")
F("f-java", T, "Java reflection is safe", "It matched on both compilers in every case, so it can replace scala-reflect where erased types are enough.", "w-descriptor", state="Works")
F("f-jackson", T, "Jackson needs an upgrade", "2.17.2 can't write an Enumeration on the Scala 3 library; 2.23.1 can. A bare case object gives {} on 2.13 and an error on Scala 3 with either.", "r-reflect w-jackson", state="Limits")
F("f-storednames", T, "Some type names are data", "Embeddable tags, field types, DAL names and query names are stored or sent. An obvious port turns Leaf into Leaf$.", "r-mixed w-golden", state="Limits")
F("f-facade", T, "A reflection shim lets old code keep its source", "The API that Optimus uses is small: about 65 operations. On 2.13 the shim forwards to scala-reflect, so 2.13 can check every answer the Scala 3 side gives. core, built by Scala 3, runs on it.", "w-facade", state="Works", data="shim")
F("f-synthetic", T, "The shim can't list members of compiler-made classes", "35 of core's classes, mostly specialised partial functions, have no Scala signature. scala-reflect reads their bytecode. The shim reports a clear error.", "w-facade", state="Limits")
F("f-reflect-odd", T, "Some differences are scala-reflect's own oddities", "It lists Java bridge methods, omits Java constructors that aren't public, and misnames inner classes. The shim doesn't copy these, so code that relies on them would change.", "w-facade", state="Limits")
F("f-toolbox", T, "A few files need more than the shim", "TypeInfoRuntime uses scala-reflect's internal API and needs a rewrite. It has one now, and the profiler's console and one test utility need a replacement for the Scala 2 REPL and toolbox.", "w-facade w-descriptor", state="Limits")
F("f-order", T, "The shim loses field order for 2.13 classes", "tasty-query keeps members of a 2.13 class in a hash map. Classes built by Scala 3 are fine, because their TASTy holds source positions.", "r-facade w-facade", state="Limits")
F("f-facade-cost", T, "The shim costs little to run", "About half a second to start, as for scala-reflect, and about 110 MB of heap against 40 MB for all of core. Its own class path reader would take over 400 MB, so the prototype replaces it.", "r-facade w-facade", state="Works")
F("f-race", T, "tasty-query has a race", "It is documented as thread-safe. If another thread loads a class between a lookup and its retry, the class is reported missing. The code is the same on its main branch.", "r-facade w-race", state="Limits", url="https://github.com/scalacenter/tasty-query/issues/433")
F("f-zinc", Z, "Incremental builds can be wrong", "Stale results on 3.10.1 include crashes at run time. Three of the cases also fail on 2.13, and the nightly compiler fixes several.", "r-stale w-zinc w-cleanci", state="Blocks", data="gaps")
F("f-nodeedit", Z, "Edits to nodes mostly rebuild correctly", "10 of 11 cases. The exception is a private node that loses @node while an inline method calls it.", "w-plugin", state="Works", data="gaps")
F("f-macrojars", Z, "Macros don't work with early output", "Scala 3 has no -Ymacro-classpath. With only early TASTy visible, modules that use upstream macros fail to compile, so they need the full class jars.", "r-buildtime w-obt", state="Limits")
F("f-early", Z, "OBT's signature caching stops working", "Early TASTy holds method bodies and positions, so any edit changes the key and rebuilds every module downstream.", "r-buildtime w-obtkey", state="Blocks")
F("f-tasty", Z, "TASTy depends on what was compiled together", "The code is the same, but each class file holds an ID taken from its TASTy. A cache keyed on content then misses.", "r-buildtime w-repeat", state="Limits", url="https://github.com/scala/scala3/issues/26551")
F("f-ide", I, "Everyday features work in IntelliJ", "The weak spots are transparent inline, match types and inferred unions. Limiting those protects editing without giving up the rest of the language.", "r-ide w-policy", state="Limits", data="policy")
F("f-ideentity", I, "IntelliJ can't see what the plugin adds", "It doesn't run compiler plugins, so entity members need an IDE extension, as on 2.13. The current one has to be rebuilt.", "r-ide w-idea", state="Limits")

# ---- risks: impact and likelihood are Claude's estimates, 1 low to 3 high
R("r-behaviour", B, "Code compiles but behaves differently", "The likeliest long tail, as hash order was for 2.13. Compile errors never show it, and a test has to exist to catch it.", "w-lints w-equiv", impact=3, likelihood=2)
R("r-stale", Z, "Stale code ships from an incremental build", "A wrong incremental result looks like a normal build. Large monorepos hit rare cases often.", "w-zinc w-cleanci", impact=3, likelihood=3)
R("r-buildtime", Z, "Builds get much slower during the migration", "Every shared module is built twice, and Scala 3 output defeats the cache.", "w-obtkey w-repeat w-obt", impact=2, likelihood=3)
R("r-reflect", T, "Runtime reflection is found late", "Uses that start from a class name don't show in a search. On the older library they give wrong answers instead of failing.", "w-inventory w-descriptor w-facade", impact=3, likelihood=2)
R("r-mixed", N, "2.13 and Scala 3 processes can't share data", "Serialized objects, stored names and persisted entities cross process boundaries while both builds are live.", "w-golden w-lints w-interop", impact=3, likelihood=2)
R("r-usermacros", S, "User-written macros need two versions", "Scala 2 macros can't be compiled by Scala 3. The number in the monorepo is unknown.", "w-inventory w-macros", impact=2, likelihood=2)
R("r-libs", Z, "A library has no Scala 3 build", "One is known, Kafka core. The full class path has not been audited.", "w-libs", impact=2, likelihood=2)
R("r-slowquery", Q, "Queries move to the client without notice", "Results stay right while load and latency grow. On 2.13 nothing counts how often this happens today.", "w-warn w-equiv", impact=2, likelihood=2)
R("r-speed", N, "Scala 3 on loom is slower", "Nothing has been benchmarked, neither loom against today's state machines nor Scala 3's code against 2.13's.", "w-bench", impact=3, likelihood=1)
R("r-pretyper", N, "A compiler release breaks the plugin", "Newer compilers already changed one phase rule that the probe relied on. The fix was one line.", "w-upstream-test", impact=2, likelihood=2)
R("r-scope", N, "The full plugin holds surprises", "The existing plugins are about 18,000 lines, and 30% has no Scala 3 counterpart yet. The prototype now covers keys, indexes, events and the DAL. It also covers nested entities and tweak handlers. Child-to-parent properties are left, and most checks.", "w-plugin", impact=2, likelihood=2)
R("r-facade", T, "The reflection shim ties us to compiler releases", "tasty-query must match the compiler's minor version: 1.9 for 3.9, 1.10 for 3.10. It has a single upstream and we now carry one fix.", "w-facade w-race", impact=1, likelihood=2)
R("r-ide", I, "Editing gets worse for users", "False errors, missing entity members, or renames that miss uses.", "w-policy w-idea", impact=2, likelihood=2)
R("r-syntax", S, "Shared code stays on old syntax for years", "The new language is mostly out of reach until 2.13 is gone, so the benefit arrives last.", "w-lints", impact=1, likelihood=3)
R("r-unmeasured", S, "The unmeasured part is larger than the measured one", "Everything here comes from the public export. The monorepo's own counts decide the cost.", "w-inventory w-modules", impact=3, likelihood=2)

# ---- work, with its phase
W("w-inventory", S, "Count problem constructs in the monorepo", "Run the lints, log every use of scala-reflect in production, and list macros and libraries. The estimates here depend on it.", state="To do", phase=1)
W("w-lints", S, "Land the lints and rewrites on 2.13", "Warn first, then fail new code, then all code. Turn on -Xsource:3-cross one module at a time.", state="Started", phase=1, data="lints")
W("w-warn", Q, "Warn when a query isn't rebuilt", "Alarm 101002 is on this branch for 2.13. Turn it on in the monorepo to get a baseline.", state="Started", phase=1)
W("w-golden", T, "Pin stored and sent names with golden files", "The files are recorded. The tests still have to run under OBT.", state="Started", phase=2)
W("w-descriptor", T, "Record type information at compile time", "One descriptor, written into the companion on both compilers, for property types, picklers, embeddables and versioning. Java reflection covers singletons and constructors.", state="To do", phase=2)
W("w-facade", T, "Finish the reflection shim", "For the long tail of code that isn't worth rewriting. core's 14 files compile against it. Next: compile the 15 files outside core that look ready, close the gaps in two more, and rewrite TypeInfoRuntime.", state="Prototype", phase=2, data="shim")
W("w-race", T, "Fix the tasty-query race upstream", "The fix is open upstream and waits for its CI and a review. Until a release has it, the shim needs its own lock.", state="Started", phase=2, url="https://github.com/scalacenter/tasty-query/pull/484")
W("w-jackson", T, "Upgrade Jackson and compare its output", "Golden JSON files on both compilers. Case objects need a serializer.", state="To do", phase=2)
W("w-obt", Z, "Build each module for both versions in OBT", "Version folders, an allowlist of modules that must pass on Scala 3, a Scala 3 Zinc bridge, and a class path for each version.", state="To do", phase=3)
W("w-obtkey", Z, "Key downstream builds on the API, not the bytes", "Use Zinc's API hashes in place of early output. Without this, pipelining gives no caching benefit.", state="To do", phase=3)
W("w-repeat", Z, "Make TASTy repeatable", "Fixes exist in the fork for sharing of equal types and four related cases.", state="Started", phase=3, url="https://github.com/retronym/scala3/pull/29")
W("w-zinc", Z, "Close the incremental compilation gaps", "Take the compiler release that contains the macro dependency fix as the minimum. Then upstream the fixes already written, and write the missing ones.", state="Started", phase=3, url="https://github.com/scala/scala3/pull/27895", data="gaps")
W("w-cleanci", Z, "Compare incremental and clean builds in CI", "Random edits on real modules, restarting the compiler between steps. The fork's Zinc benchmarks already do most of this.", state="To do", phase=3)
W("w-libs", Z, "Audit third-party libraries", "List those with no Scala 3 build, then isolate or replace each.", state="To do", phase=3)
W("w-macros", S, "Provide Scala 3 versions of macros", "151 definitions in 29 files. The signature stays the same and only the implementation is split.", state="Prototype", phase=4)
W("w-priql", Q, "Port the query macros", "Normalise Scala 3 trees to scalac's shapes, then port the existing passes. A plugin phase picks node versions. All are ported onto the real module; the DAL binders are untested.", state="Started", phase=4)
W("w-agent", N, "Teach the loom agent about Scala 3 classes", "Forwarders, boxing bridges, lambda names and function types that aren't serializable.", state="Done", phase=5)
W("w-plugin", N, "Build the Scala 3 entity plugin", "Keys, indexes, events, references that load on demand, entities inside classes and tweak handlers work. Next: child-to-parent properties, then automatic async and the checks.", state="Prototype", phase=5)
W("w-upstream-test", N, "Agree a contract for early plugin phases", "A test upstream that keeps phases before typer working.", state="To do", phase=5)
W("w-bench", N, "Benchmark the first real module", "Loom against state machines on 2.13 first, then Scala 3 against 2.13.", state="To do", phase=6)
W("w-modules", S, "Port modules from the bottom up", "priql, core and the 13 modules below it compile and run in probes. So do the dal, platform and profiler modules, apart from code that needs sources the public export lacks. The example programs run on top of them.", state="Started", phase=6)
W("w-linkcheck", Z, "Check that class files link while builds are mixed", "Run the link check on every module that uses jars from the other compiler. It works on everything from core to the profiler.", state="Prototype", phase=6)
W("w-sig", S, "Fix the value class signature in the compiler", "In a separate session, on the fork. Sending it upstream is a separate decision.", state="Started", phase=3)
W("w-equiv", B, "Prove both builds do the same", "Compare the call each compiler resolved, the nodes and loom metadata, and the query trees. The comparison of property infos exists and should run on every module.", state="Started", phase=7)
W("w-interop", N, "Test 2.13 and Scala 3 processes together", "Distribution, persisted entities and DAL messages in both directions.", state="To do", phase=7)
W("w-policy", I, "Open Scala 3 features one at a time", "Each once the IDE, debugger and incremental compiler handle it. Lints hold the line.", state="Proposed", phase=8, data="policy")
W("w-idea", I, "Rebuild the IntelliJ extension for entities", "It describes the members the plugin adds. Compiled classes need none if the plugin avoids marking members synthetic.", state="To do", phase=5)

# ---- decisions
D("d-reflect", T, "Replace runtime reflection on 2.13 before starting the Scala 3 build?", "Yes. No Scala 3 process can run Optimus until it is gone, and the work ships on main today. The reflection shim lowers the cost, because code in the long tail only changes its imports.", "w-descriptor w-facade w-jackson", phase=2)
D("d-given", S, "How is the given API spelled in user code?", "Add an alias and rewrite to it. Backticks work on both compilers but read badly. This repo has about 73 uses.", "w-lints", phase=1)
D("d-target", Z, "Is 3.9 the target?", "Yes, as the current LTS. The fixes for stale macros are not in a release yet, so the exact minimum depends on where they are backported.", "w-obt w-zinc w-facade", phase=3)
D("d-213", S, "Is a private 2.13 build for language backports, or only diagnostics?", "Diagnostics first, then using parameters. Prototype enum before deciding on it. IDE support may cost more than the compiler change.", "w-lints", phase=1, data="syntax")
D("d-rows", Q, "Do new { } query rows keep working unchanged?", "Yes for existing code, with a named Row for new code. Keeping them adds a broad implicit.", "w-priql", phase=4)
D("d-limits", I, "Which Scala 3 features stay limited after 2.13 is gone?", "Keep compiler-computed types in libraries and use braces everywhere. Allow the everyday features.", "w-policy", phase=8, data="policy")

kinds = {i["id"]: i["kind"] for i in items}
order = dict(evidence=0, finding=1, risk=2, work=3)
assert len(kinds) == len(items)
for l in links:
    assert l["target"] in kinds, l
    if kinds[l["source"]] != "decision": assert order[kinds[l["source"]]] < order[kinds[l["target"]]], l
for i in items:
    if i["kind"] in ("finding", "risk", "work"): assert any(l["target"] == i["id"] for l in links), "nothing leads to " + i["id"]
    if i["kind"] == "work": assert i["phase"], i["id"]
json.dump(items, open("items.json", "w"), indent=1); json.dump(links, open("links.json", "w"), indent=0)
import collections; print(collections.Counter(kinds.values()), len(links), "links")
