# Type descriptors for pickling, versioning and the DAL schema

Five classes make 86% of the hard-to-replace calls to `scala-reflect` in the DAL round trip: calls that start from a class, a symbol or a type found at run time. This note says what each of them asks, which answers the compiler could write down instead, on both compilers, and what would stay on cross-version reflection (`optimus.reflect`). All four steps are done, except for the field lists of the DAL schema: storing and reading an entity on 2.13 or Scala 3 no longer needs reflection.

**The proposal:** one small descriptor of a type, and one record per stored class that lists its members with their descriptors. The entity plugin writes the record into the class file as a Java annotation. Storing data, and working out shapes for versioning, then need no Scala reflection for classes that carry the record. Code that takes any class, or hands out reflection types, stays on `optimus.reflect`.

## Who uses the five classes

| Class | What it does | Callers in this repo |
|---|---|---|
| `PicklingReflectionUtils` | Finds the pickler for a type | Every stored or sent value |
| `VersioningUtilsBase` | Turns a type into the `RegisteredFieldType` that a stored shape names | The versioning and index macros on 2.13. At run time, only `TypeInfoRuntime` |
| `TypeInfoApiBase` | Finds the stored members of an entity, event or embeddable | Only `TypeInfoRuntime`, which only tests call |
| `MetaDataClassInfo` | Lists fields, keys and indexes for the DAL schema | None outside its package |
| `ReflectionHelper` | Reads annotations, names and field values for the schema | None outside its package |

So four of the five, as far as they run in a program and not in the compiler, have no caller here outside tests. Their callers are presumably in the monorepo. In the round trip they ran because the test program calls them. **Their call counts say nothing about how often production uses them.** Only the pickling counts come from storing and reading data.

## What a descriptor holds

Two shapes, shown as Scala for reading:

```scala
// A type, as far as storage cares
TypeDesc(cls: Class[_], name: String, args: List[TypeDesc], form: Form)
// Form: plain | existential | intersection(parents) | wildcard(low, high) | enumeration(object)
//     | valueClass(erased name) | parameter(index), which only a ClassDesc needs

// A stored class: only what the class itself declares
ClassDesc(kind: Kind, annotations: List[AnnotationDesc], parents: List[TypeDesc], members: List[MemberDesc])
MemberDesc(name: String, role: Role, tpe: TypeDesc, annotations: List[AnnotationDesc])
// Role: stored | backed | computed, a @key def | extra, a val of an embeddable outside its first parameter list
```

Four of these choices are forced by what the five classes ask:

- **The full name is recorded**, not worked out from the class. Stored shapes hold `Holder.Leaf`, where the class is called `Holder$Leaf$`. A member of a package object is stored without the `package` part that its class name has. Undoing `$` is a guess.
- **Type arguments are recorded.** Java's generic signatures turn `Option[Int]` into `Option[Object]`.
- **An enumeration value records its object.** `Day.Value` and `Colour.Value` have the same class, `scala.Enumeration$Value`.
- **A class records only its own members and its parents in order.** Inherited members are joined at run time, as reflection does today. Copying them in would go stale when a parent in another module changes.

`TypeInfo`, which PriQL's macros already make on both compilers, is close to `TypeDesc` but not enough. It has the classes and type arguments, but not the stored name or the enumeration's object. It also has an equality and a list of properties that queries depend on. Better to keep the two apart, and add a conversion if one is needed.

### Checked on both compilers

`TypeDescTest` makes descriptors from reflection types: those of every stored field in the golden-name tests, and awkward ones such as `Option[_]`, `Tree with Trait` and `List[Nothing]`. For each, it compares four answers with those of the reflection code: the registered field type, the key that picks a pickler, the manifest that unpicklers use, and the order of superclasses, which decides between two rules that match. All are the same, on both compilers.

The macros write the same descriptors. The test compares them with those made from reflection for all of these types, on each compiler, and checks that a reflection type can be made back from each.

Some odd answers have to be kept on purpose, because shapes may be stored with them:

- `Any` registers as `java.lang.Object`, but its pickler key is `scala.Any`.
- `Nothing` registers as `Boolean`, since it conforms to every type and `Boolean` is tested first.
- An intersection takes its registered name from its erasure, the first parent in the cases tried, but its kind from any parent.
- A class that extends `AnyVal` registers under the name of what it wraps: `Unknown(scala.Double)` for a class around a `Double`.

## Where the descriptor lives

It has to be found from a `Class`, because picklers for subtypes and the schema start there.

| Option | For | Against |
|---|---|---|
| **1. A Java annotation on the class, kept at run time** | Read without running any code of the class. Works for traits, objects and classes nested in classes. `@embeddable` is already read this way on both compilers | The type tree has to be encoded, as a string or as nested annotations. The class file grows |
| 2. A method on the companion | Ordinary code, no encoding | Reading it runs the companion's initialiser, which the schema code avoids today. A companion inside a class or trait has no static instance |
| 3. The metadata files (`entity.json` and others) | The schema code reads them already | Pickling would have to load metadata for the whole class path to store one value |

Option 1 is the best fit. `@entity`, `@event` and `@stored` can't be reused, because they are dropped at run time. A new annotation avoids changing them.

For code that names its type, such as `picklerOf[T]`, a macro makes the `TypeDesc` in place, as `TypeTag` does. It is passed as an implicit `TypeDescOf[T]`.

## The five classes

### `PicklingReflectionUtils`

| Asks reflection for | With a descriptor |
|---|---|
| A cache key and name for a type (`tpeDeepDealias`, `extractName`) | The descriptor itself, and its name. Aliases are resolved at compile time |
| Superclasses, to find a rule such as "any `Entity`" | `isAssignableFrom` on the class, with enumerations before embeddables as now |
| A `Manifest` | Built from the descriptor |
| Constructor parameters of an embeddable, with `T` replaced in `Box[T]` | The members of its `ClassDesc`. `parameter(index)` is replaced from the arguments |
| The encoded short name that is stored as `_tag` | Derived from the class, and compared with the golden files |
| A companion | Java reflection first, as now. The fallback for embeddables inside a class or trait stays on `optimus.reflect` |

**Both compilers:** the registry, factories and embeddable picklers are shared source, and work on descriptors on both.

**Stays on `optimus.reflect`:** types that a program builds at run time (`picklerOfAppliedType`), and custom picklers that ask for a `Type`.

**Callers notice** two public signatures, but the same source compiles:

- `picklerOf[T]` and `unpicklerOf[T]` ask for a `TypeDescOf[T]`. For a type parameter, the macro uses a `TypeDescOf` or a `TypeTag` in scope, so helpers with a `TypeTag` bound still compile. So does code that passes a tag explicitly.
- `CustomPicklingSpec` has a second `pickler` and `unpickler` that take a `TypeDesc`, and call the old ones by default. A spec that extends `TypeDescPicklingSpec` writes only the new ones, and then needs no reflection. The specs written with `CustomPickling[T]` ignore the type and need no change.

### `VersioningUtilsBase`

One long method, `fieldType`, maps a type to one of about 50 registered types. The order of its tests matters. The same rules exist twice: here, and in `FieldTypeMacro` for Scala 3 macros.

With a descriptor the rules become an ordinary function from `TypeDesc` to `RegisteredFieldType`, used at run time on both compilers. On Scala 3, `FieldTypeMacro` can go too: the macro makes a descriptor and calls the function.

An entity can't be recognised at run time by `@entity`, which is dropped from the running program. The annotation `@EntityMetaDataAnnotation`, which both plugins add, stands in for it. The hand-written base classes, such as `Entity`, have that one too and are left out by name. An event has no such annotation, so anything that extends `BusinessEvent` counts.

On 2.13 the versioning macros also need the answer while compiling, to check transformers. `VersioningUtilsBase` stays for them until 2.13 is dropped. A test over the golden types has to hold the two copies together.

**Stays on `optimus.reflect`:** nothing.

**Callers notice** nothing. The registered types are stored, so the golden files must not change.

### `TypeInfoApiBase`

It walks the parents of a stored class, picks the members marked `@stored`, `@backed` or `@key`, and handles the extra members that the plugin made, such as `foo$impl`. Most of its calls look at annotations, names and flags. The plugin knew all of this when it made those members.

With a `ClassDesc`, the plugin records each stored property once, under its real name, with its role and whether it is a key. Matching on `$impl` and `$backing`, and on the synthetic flag, goes away at run time. A property that is declared more than once keeps today's rule, which takes it from the first class in linearisation order. That is why parents are recorded in order.

**Both compilers:** both plugins must record the same members. This is the main risk. Without the plugin's `@stored` marks, Scala 3 gave every entity an empty shape and no error. A stored class without a record should be an error, not an empty shape.

**Stays on `optimus.reflect`:** `getFieldType`, which returns a `Type`. Nothing in this repo calls it from outside.

**Callers notice** nothing if they use `shapeOf` or `getRegisteredFieldType`. Generic parents need care: a field of type `T` declared in a generic entity is not resolved for the subclass today, and stored names may depend on that.

### `MetaDataClassInfo`

Flags, parents and children already come from the metadata files. Reflection adds the class's name, its fields with their types, and the annotations of each field with their arguments, such as `@indexed(unique = true)`.

A `ClassDesc` covers these. It has the annotation arguments that the source gives, and defaults come from the annotation class. The list has to hold what the schema counts as a field, which includes `@key` defs that aren't stored.

The schema lists stored vals and `@key` defs. Other defs are left out, even if they are `@indexed` or `@projected`, and `SchemaFieldsTest` keeps it that way. A record has to do the same.

**Both compilers:** the order of fields changes. Today it is the order of `members`, which on Scala 3 is not available for classes built by 2.13. The record would keep source order everywhere.

**Stays on `optimus.reflect`:** `TypeClassInfo`, the sibling for all other types. It accepts any class, including ones the plugin never saw.

**Callers notice** the most here. `ClassInfo.classSymbol`, `AnnotationInfo.a`, `AnnotationInfo.isType(tpe)` and `SymbolFieldInfo` expose symbols, types and trees. They can stay as lazy values on `optimus.reflect`, so that callers who don't use them don't load it. `isType[A]` with a `ClassTag` can stand beside `isType(typeOf[A])`.

### `ReflectionHelper`

Two halves:

| Part | Outcome |
|---|---|
| `isKey`, `isIndexed`, `isProjected`, annotation arguments, `typeString` | Answered by the descriptor for stored classes. Finding default arguments by calling the annotation's companion goes away |
| `candidateMembersFor`, `reflectValue`, `reflectValueOrException`, `mirror`, `getClassSymbolFromName` | Take or return symbols, for any class. Stay on `optimus.reflect` |

**Both compilers:** the second half compiles on both but wasn't run by any test here, because nothing in this repo calls it. A comment names a monorepo project with a similar helper, so callers are likely there.

**Callers notice** nothing.

## What is left on `optimus.reflect`

- Types built at run time, and custom picklers that ask for a `Type`
- Any class the entity plugin didn't compile: `TypeClassInfo`, `candidateMembersFor`, `reflectValue`
- Public members that return a symbol, type or tree
- Embeddables in a jar built before the record existed

For the last group, the descriptor is made from reflection when the annotation is missing. That lets the change land on 2.13 without rebuilding everything at once. The fallback should be counted, so that it is visible when nothing needs it any more.

## Order of work

Each step works on 2.13 alone and leaves stored data unchanged.

1. **Done.** `TypeDesc`, a way to make one from a reflection `Type`, and the two functions that use it: pickler lookup and `fieldType`. No plugin change. The golden files and a comparison with the reflection code check it.
2. **Done.** The macro that makes a `TypeDesc` for a named type, and the changed `picklerOf` and `CustomPicklingSpec`.
3. **Done.** The class record, written by both plugins. Tests compare it with what reflection finds for every stored class.
4. **Done, except for the schema's field lists.** Embeddable picklers, the types of stored properties, shapes, and the names in the schema read the record.

### What step 1 changed

- **A repeated lookup by reflection type is faster**, because the descriptor is kept for each reflection type: 9 ns where it took about 230 ns on 2.13, and 17 ns where it took 150 ns on Scala 3. That is one thread asking for the same eight types. The first lookup takes as long as before, since it still starts reflection.
- **Every lookup now loads the class**, with the class loader of `core`. Before, some picklers were found without that, such as those for entities. A program that stores classes from another class loader could notice.
- A structural type such as `A { def x: Int }` gets the manifest of its parents. It got that of its erased class before.

### What step 2 changed

- **A type that code names needs no reflection to pickle**, unless it is or contains a sorted collection, whose ordering may be written against a reflection type. `probes/platform-full` stores and reads a map, a set of enumeration values, a tuple, a date and Java enums, and checks that neither `scala-reflect` nor `tasty-query` is loaded, on both compilers.
- **The rules for picklers and unpicklers take descriptors.** Those for orderings still take a `Type`, because `OrderingFactory` is the one that users can write.
- **Where the type is unknown, `T` with neither a tag nor a descriptor, it is still a compile error**, with a new message.
- A type made back from a descriptor has the upper bound where the original had an unknown argument: `Option[Tree]` for `Option[_ <: Tree]`. Only code that asks for the reflection type sees this.
- Code that calls `picklerOf` or extends `Factory` has to be recompiled.

### What step 3 changed

Both plugins add `@ClassRecord` to stored entities, events and embeddables. `ClassDesc.of(cls)` reads it, and its comment describes the format, one string for each member:

```
entity:Holder.Deal|Holder$Deal optimus.platform.entity optimus.platform.stored(projected=true)
Holder.Priced|Holder$Priced
id s scala.Int optimus.platform.key
ref s java.lang.String optimus.platform.indexed(unique=true)
parts s scala.collection.immutable.Map[java.lang.String,scala.Option[Leg]]
```

- **Both compilers write the same text.** `ClassDescTest` compares it with a golden file, and `probes/platform-full` compares all stored classes of the DAL and platform modules. All 102 are identical, with 207 members. Members are written in source order, because the order in which 2.13 holds them changes with the other files of the compilation.
- **The record agrees with reflection** on the type of every member, the shapes for versioning, and the names, keys, indexes and projections that the schema lists.
- **The record names its own class** where that is more than the name of the class file: for nested classes, objects and generic classes. Without it, a lookup that starts from a class would need reflection to find the stored name.
- **Generic embeddables work.** A type parameter is recorded by its index and its bounds, and `instantiate` replaces it. The result equals the constructor types that reflection gives for `Pair[Int, String]`.
- **Class files grow by about 5%** for the classes that have a record, 320 bytes each on average. One record takes about 20 microseconds to read. Nothing that is stored or sent changes.
- **Only some annotations are recorded:** `@stored`, `@entity`, `@event` and `@embeddable` on the class, and `@key`, `@indexed`, `@projected` and `@stored(childToParent = true)` on members, with boolean and integer arguments. A schema client that looks for other annotations still needs `optimus.reflect`.
- **A `@backed` def is recorded under its own name.** The schema and the stored entity have the property `backed$name` instead, which both plugins add for the tweaked value. A reader of the record has to derive that name.

The test classes exposed two faults in the Scala 3 plugin, both fixed. A stored `val held: T` in a generic entity was loaded lazily, as if `T` were an entity, and a subclass with `val held: Int` was rejected. An `@event` inside an object was accepted, which 2.13 rejects.

### What step 4 changed

- **Entities, events and embeddables are stored and read without reflection.** A probe writes, reads, links and queries by index in an in-memory DAL, and neither `scala-reflect` nor `tasty-query` is started, on both compilers.
- **That program starts faster:** 1.7 s where it took 2.3 s on 2.13, and 1.3 s where it took 2.1 s on Scala 3. It is the median of five runs of a small program that stores ten entities, so a large application gains the same fraction of a second, not the same share.
- **Inherited properties are found through the recorded parents**, with the type arguments that the class passes to them.
- **Classes without a record still work.** Their descriptors come from reflection, as before. The round trip gives the same results if all of its classes lose their records, or only its traits. A shape is taken from records only if every stored parent has one, so that no inherited member is missing. The agent's counter shows when the fallback is used.
- **Results did not change.** For every stored class of the DAL and platform modules, the type of the class, the types of its stored properties and its shape are the same as those from reflection.
- **Embeddables behind an unknown type argument can now be stored**, such as `Option[_ <: Animal]` or `Cage[_ <: Dog]`. The pickler is that of the upper bound. Before, most of these failed with an exception.
- **`getRegisteredFieldType` finds fields with encoded names**, such as `odd-name`. Before, it failed on 2.13 and answered `Boolean` on Scala 3.

Two uses of reflection had nothing to do with types. `RuntimeMirror` started reflection even for an object that Java can find, and the companion of an embeddable used it to find the primary constructor. Java now answers both, unless the class has several constructors.

**Left on `optimus.reflect`: the field lists of the schema.** `ClassInfo` takes names and the `projected` and `contained` flags from the record, but `fields()` still uses reflection. A field hands out the type, symbols and annotation trees, and the record has neither its visibility nor annotations other than the storage ones. The order of the fields would also change, which callers can see. Nothing in this repo calls it outside tests.

### Custom pickling and the order of use

An embeddable with custom pickling and no type parameters could be stored in two shapes. The registry kept the answers with and without custom pickling in one cache entry, so the first use in a process decided for both. A class that writes itself as `6` was then stored as `(_tag -> S, i -> 3)`. The 2.13 code had this before the migration.

| Use | Pickler now |
|---|---|
| A field, or a key that is a single property | The custom one |
| `unsafePicklerOfClass` and `unsafeUnpicklerOfClass`, which 2.13 transformers, `@projected def` in an embeddable and queries on a projected embeddable go through | The custom one, as these handle the data of fields |
| Any other key, such as `@key def k = a.b` | The normal one, in a cache entry of its own |

A test asks in both orders on both compilers. The macros that write transformers are not in the public export, so no real transformer was tested.

**Check before this reaches production:** a process that asked by class first may have stored fields in the normal shape, and a custom unpickler probably can't read those. Look for embeddables that have `customPickling` and no type parameters, and for code that calls the two methods directly.

## Not known yet

- **How much the monorepo uses the schema classes.** This decides whether it is worth moving the field lists too. The agent's counter would answer it.
