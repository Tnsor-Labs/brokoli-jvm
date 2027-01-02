# JVM-ADR-002: The task processor and its task file

**Status:** accepted
**Date:** 2026-11-10

## Context

[JVM-ADR-001](./001-task-api.md) defines what a task method looks like. Something has to turn that signature into the contract core works with, which has two parts:

- **The node interface.** It sits on the task node in the IR (`"interface"` in core's `pipeline-ir-2.2.json`) and follows `task-interface-v1.json`. Core validates every input and output row against the record it declares (`engine/task_dataset.go`).
- **Pipeline parameters.** A task's other parameters become pipeline-level parameters, because no per-node parameter binding exists yet. Python's `interface_inference.py` does the same, and core's `fixtures/task-interface/differential/README.md` explains why.

Core never computes an interface digest itself. A task bundle carries `interface_digest`, and the engine only checks that the task's result echoes it (`engine/task.go`). For now `brokoli bundle jvm` puts the source digest there.

Core also owns six cross-SDK vectors in `docs/schema/fixtures/task-interface/differential/`. Every official SDK's tests must compile each vector's declaration to exactly its expected interface or parameters.

Two facts about the JVM shape the design:

- Only an annotation processor can read a method signature at build time without loading the user's classes.
- Since JDK 23, javac runs no processor it finds on the classpath unless the build names it.

## Decision

`brokoli-task-processor` is an annotation processor, in its own artifact. It writes one file per class that declares tasks: `META-INF/brokoli/tasks/<binary class name>.json`. The file is UTF-8 whatever the build's source encoding, written through a strict encoder. It holds `format` (`brokoli.jvm-tasks/v1`), the class, and for each task its method, display name, node interface (or `null`) and pipeline parameters. The bundle plugin and the pipeline builder read this file; nothing reads the annotations at run time.

The display name is the one the Python SDK gives, because the same pipeline shows the same task names in both SDKs (#9):

- Without `@Task(name = ...)`, the method name is split into the words that Python would write with underscores, and these get what `func.__name__.replace("_", " ").title()` gives in Python (`_resolve_name` in `brokoli/decorators.py`). A run of capitals is one word, so `parseHTTPResponse` is `Parse Http Response`, as `parse_http_response` is in Python. Keeping `HTTP` would need the same change in the Python SDK.
- A letter after a digit, or after a letter that has no upper and lower case, is a capital: `load2db` is `Load2Db`, and `导入csv` is `导入Csv`. The capital is the title case of the letter, which for a Georgian letter is the letter itself, so `ჩატვირთვა_დღე` is `ჩატვირთვა დღე` (#199).
- A name in `@Task(name = ...)` is kept as it is written, with the spaces around it, as Python keeps it. A blank one is refused, because core takes no bundle without a name.

The interface follows Python's inference rule for rule:

- `Rows` leaves a port's row unknown, and a `List` of a record declares it.
- When both ports are unknown, there is no interface (`null`).
- When only one is known, the other port is `{"kind": "dataset", "row": {"kind": "unknown"}}`.
- Record fields are all `required: true`, in declaration order, with `additional_fields: false`.

Types map as in Python:

| Java | BPTD kind |
|---|---|
| `long`, `Long` | `int64` |
| `int`, `Integer` | `int64` with `"minimum": "-2147483648"` and `"maximum": "2147483647"` |
| `double`, `Double` | `float64` |
| `float`, `Float` | `float64` with `minimum` and `maximum` at `-3.4028234663852886E38` and `3.4028234663852886E38` |
| `boolean`, `Boolean` | `boolean` |
| `String` | `string` |
| `BigDecimal` | `decimal` |
| `LocalDate` | `date` |
| `Instant` | `timestamp` |
| `Duration` | `duration` |
| `byte[]` | `bytes` |
| an enum with at least one constant, whose values are its constant names | `enum` |
| `List<T>` | `array` |
| `Map<String, T>` | `map` |
| a record | `record` |

The bounds on `int` and `float` apply wherever the type appears: a parameter, a record field, a list item or a map value. Core checks them on every value and every default (`pkg/taskinterface/value.go`), so it refuses a value the task could not hold instead of passing it on.

A record or enum must be reachable from the task's package, because the generated entry method lives there and has to build the record and read the constants. Neither it nor any class it is nested in may be `private`, and each must be `public` when it is in another package.

Nullability works like this:

- **Nullable:** a value is nullable when it carries any annotation whose simple name is `Nullable`, on the declaration or on the type. That includes JSpecify, Jakarta, JetBrains and the Checker Framework.
- **Non-null:** every other value. A boxed type is not nullable by itself.
- **Primitives:** `@Nullable` on a primitive is refused.

A `@Default` value is read as its parameter's type and written in the form core's `ResolveParameters` validates:

- **Plain values:** `int64`, `float64`, `boolean`, `string`, `enum` and `date`.
- **Tagged values:** `decimal`, `timestamp`, `bytes` and `duration`, written as `{"$bptd": ...}`, normalized as `task-interface-canonicalization.md` requires:
  - a timestamp in UTC with `Z`;
  - a duration with one sign;
  - no negative zero.
- **Bounds:** an `int` or `float` default must lie inside the bounds above.
- **Text:** a `@Default` value and a `@Task` name must be valid Unicode, so an unpaired surrogate is refused. Canonicalization rule 1 rejects invalid Unicode, and a lenient UTF-8 writer turns the surrogate into `?` without an error.

A type that does not resolve yet, because another processor generates it in a later round or because an import is missing, is not an error of this processor. The class is read again in the next round. If the type still does not resolve when processing ends, the class gets no task file and javac reports the missing symbol. The same goes for a constant in `@Task(name = ...)` or `@Default(...)`, whose value javac refuses to give with an `AnnotationTypeMismatchException`.

Anything the processor cannot describe is a compile error on that method or parameter. When the cause is a field of a record, the error is on that field, or, if its record comes from a jar, on the nearest field around it whose record is compiled with the task, and else on the method or parameter. The processor passes javac the private field and not the record component: both are on the same line, but javac 17 gives an error on a component no line at all. javac first calls the processor in the round that has a `@Task`, and calls it in every round after that. So when another processor generates the task's class and no `@Task` was there before, the processor does not know the records of the earlier rounds, and the error is on the method or parameter. Asking javac for every annotation would tell it, but then the processor runs in every module that has it on its path. The message starts with `@Task method Class.method`, then the parameter and the path inside it, such as `@Task method Tasks.run parameter shift.starts[] is a java.time.LocalTime, which has no Brokoli type; use ...`. A class with an invalid task gets no task file.

The interface digest is computed by the bundle plugin, from the interface in this file, by the rule in `task-interface-canonicalization.md` section 5.

## Consequences

### Positive

- The task interface is derived from the signature at compile time, so the two cannot drift. This is ADR-036's main claim for a JVM SDK.
- The output is checked against core itself. The tests compile Java declarations for core's six differential vectors and compare the result field by field. Every task file any test writes is validated against core's schema, and CI fails when the vendored copies differ from core.
- A mistake shows up in the IDE as a compile error on the line that caused it, not as a failed run.

### Negative

- Python skips a parameter it cannot type, with a warning. Java refuses it, because the generated entry method (next PR) has to convert every parameter it passes to the task, and it cannot convert a type it does not know.
- `@Default` covers scalars only. A default for a `List`, `Map` or record parameter is refused.
- An edge from a producer with no bounds, such as a Python `int`, to a JVM `int` is `unverified` in core's assignability check, not compatible. Core does not block an `unverified` edge (`engine/validate.go`), and its bound check still refuses a value out of range at run time.
- Builds on JDK 23 and later must name the processor, for example in `annotationProcessorPaths`. The README shows how.

### Deferred

- The generated `Class_BrokoliTasks` entry method, and the `entrypoint` it adds to the task file.
- Per-node parameter bindings (ADR-032 section 7), which move parameters from pipeline level into the task interface, once core has a consumer for them.
- Parameter collisions. Parameters are pipeline level, so two tasks in one pipeline can declare the same name. The pipeline builder must do what Python's `Pipeline._merge_parameter` does: share a declaration that is identical, and refuse one that differs in any way, whether type, `required` or default.

## Alternatives considered

- **Reading the compiled classes in the bundle plugin, by reflection or bytecode.** It works without a processor, but every error would surface at packaging time instead of in the IDE, and the plugin would have to load user classes.
- **Skipping unmappable parameters with a warning, as Python does.** The entry method could not pass those parameters to the task.
- **Treating boxed types as nullable.** There would be no way to mark a `String` or a record nullable, and no way to make an `Integer` non-null.
- **JavaPoet for writing files.** Square's JavaPoet is archived; Palantir's fork is maintained, but it would be the processor's only dependency, for a JSON file and a short generated class.
- **One index file for all classes.** A per-class file lets incremental builds rewrite only the classes that changed.

## Follow-ups

- Generated entry method and `getDecimal` (#3, the second processor PR).
- Bundle plugin computing `interface_digest` from the task file (#3, week 5).

## Update (2026-11-10)

The task file now has an `entrypoint` for each task, `<package>.<Class>_BrokoliTasks#<method>`, naming the entry method the processor generates next to it. A class with an invalid task gets neither the file nor the generated class. A null interface stays null in the task file: [JVM-ADR-003](./003-generated-entry-method.md) records why a `task` node still needs `input` and `result` ports, and where they are filled in.

## Update (2026-11-18)

Four places where the processor ignored what a user wrote now follow the rule that it describes a type or refuses it:

- **A nullable map key,** `Map<@Nullable String, Long>`, is refused: a Brokoli map's keys are never null. The Python SDK does not describe `dict[Optional[str], int]` either, because its key check is `dict_args[0] is str` (`brokoli/interface_inference.py`).
- **A nullable row type,** `List<@Nullable Reading>` on the input or the result, is written as the row record with `"nullable": true`, as the Python SDK's `_dataset_port` writes `list[Optional[Reading]]`. Core's schema allows a nullable `row`, and `pkg/taskinterface` checks it in `assignRow`. The generated entry method already reads and writes a null row as null. Before, the annotation was dropped and the row was written as non-null.
- **Nullable input rows or a nullable result,** `@Nullable Rows input` or a `@Nullable` return type, are refused. The harness never passes null input rows, because `TaskValues.input` reads an empty list when there are none, which is empty `Rows` or an empty `List` of records, and a task with nothing to return returns an empty list or `Rows.empty()`. The Python SDK writes `Optional[list[Row]]` as a port with an unknown row, without a warning.
- **A generic record,** `record Pair<T>(T left, T right)`, is refused with a message naming the record and its type parameters, where before it was refused because `T` "has no Brokoli type". The Python SDK cannot describe a generic dataclass either: `get_type_hints` gives `T` back, and it writes no interface. Resolving the components with `Types.asMemberOf(declaredType, component)` would describe more than the Python SDK does, and the generated entry method would have to build the record with its type arguments; it can be added when a task needs it.

The processor never claims `@Task` or `@Default`: `process` returns `false`, so another processor still sees them, as Error Prone's DoNotClaimAnnotations rule and AutoValue do. Under `-Xlint:all`, javac then warns that no processor claimed them. The README shows `-Xlint:-processing` for a build that uses `-Werror` (#16).

A `float64` in the task file is written as the shortest decimal that reads back as the same `double`, laid out by ECMAScript's Number-to-string rule, as RFC 8785 section 3.2.2.3 requires: `1e+23`, `0.000001`, `5e-324`. That is the text Go's `encoding/json` and JavaScript's `JSON.stringify` write, and the same source now gives the same task file on JDK 17, 21 and 25 (#10). `Double.toString` is not used directly, because before JDK 19 it does not always give the shortest digits (JDK-4511638). The bundle plugin renders `interface_digest`'s canonical JSON with the same writer, `dev.brokoli.task.internal.JsonNumbers`.

## Update (2026-12-29)

The task file has the `effects` of each task, `pure`, `idempotent_with_key` or `non_idempotent`, also when `@Task` does not say (#177). `brokoli-bundle` refuses a task file without them, because an older processor would otherwise drop what a task declares and its bundle would say `pure`.

## Update (2027-01-01)

A `@Task` method can have several outputs and several inputs (#201). Core runs them since v0.37.0 (ADR-032, update of 2026-12-30), and both SDKs declare them. The interface is the one the Python SDK writes, which a test compares with the differential fixture `task_ports`.

**Outputs.** A method that returns a record has an output for each component, with its name. The type of the component says what the output is:

| Component | Port |
|---|---|
| `Rows`, a `List` of a record | `dataset` |
| `byte[]` | `artifact` |
| any other type of the table above | `scalar` |
| `@Nullable` | `"cardinality": "optional"`, and the type is not `nullable` |

Returning a record was a compile error before, so no task changes. A record whose only component is `result` is refused, because core gives a task with only that output no named outputs and takes the value itself.

**Inputs.** The first parameter is always an input. Each parameter with `@Input` is one more: `Rows` or a `List` of a record is a `dataset`, `Artifact` an `artifact`, and any other type a `scalar`. `@Nullable` makes the port optional. With one input, the port is `input`. With several, each has the name of its parameter, the first one too, as in Python. A `List` of a record without `@Input` is still a parameter of the run, and `Rows` or an `Artifact` without it is an error that says to add it.

An `@Input byte[]` is refused, because core does not give the task the content of a file but the row that says where it is. That row is an `Artifact`, as it is a dict in Python and an object in TypeScript.

Considered and not chosen:

- **`@Task(outputs = {"orders", "refunds"})` and a returned `Map`,** as Python and TypeScript look. A wrong name or type would only fail in the run, and the processor could not write the types of the outputs. Flyte's Java SDK also declares the outputs as a class with a typed field for each.
- **No `@Input`.** Python knows an input from what is connected when the pipeline is built. The processor runs before that, and a second `List` of a record already means a parameter of the run.
- **One record with all the inputs,** as in Flyte's Java SDK. It needs one more record for each task, and a task with one input would look different from a task with two.

**`@Nullable byte[]`** was read as not nullable when the annotation is one of the type, such as JSpecify's, because Java then puts it on the `byte`. For an output that hides that the file may be left out, so it is now refused wherever a `byte[]` can be, with an error that says to write `byte @Nullable []`. Error Prone's `NullablePrimitiveArray` reports the same.

The media type of a file, a file as the only result and a `Map` of files are left for #118. They are in the next two updates.

## Update (2027-01-01): a file or one value as the only result

A `@Task` method may return a `byte[]` or one value, and not only rows or a record of outputs (#118). The port is still `result`, and its kind is the one that the same type has as a component of a record: `artifact` for a `byte[]`, `scalar` for any other type of the table. The Python SDK does the same for `-> bytes` and `-> int`, and a test compares the three interfaces with the local case `task_results`.

- **A `String` is a value,** as `str` is in Python, though core's harness also takes one as the content of a file.
- **The media type** comes from `@MediaType("application/pdf")`, on the method or on the component, and is written as the only item of `media_types`. Core takes the first item for the file and refuses a file whose media type is not in the list, so a second one would have no effect. Neither SDK can say a media type.
- **A text that is not a media type** of RFC 6838, with or without parameters, is a compile error. Core does not check it. It compares a text with a space at either end with one without, and the run fails.
- **`@MediaType` where there is no file** is a compile error: on rows, on a value, on a method that returns a record of outputs, and on a component of a row.
- **`@Nullable`** is refused on a file or a value that is the only result, because core needs a value there. An output that may be left out is a component of a record.
- **`Map<String, byte[]>`** is refused, as a result and as an output. The next update makes it several files.

Considered and not chosen:

- **`@Produces`,** the name in Jakarta REST. It would be a second annotation with that name on the classpath of many projects, and core and `Artifact` say media type. The Mule SDK for Java has `@MediaType` for the same.
- **`@Task(mediaType = ...)`.** A component of a record would still need an annotation of its own.
- **Taking the media type from the content.** Core does not guess it either.

## Update (2027-01-02): several files

A `Map<String, byte[]>`, as the result or as a component of the record of outputs, is several files, each with its name (#118). Until now it was refused. The port is a `collection` whose items are an `artifact`, with a `string` as the key. Neither SDK writes one from the types of a function, but the Python SDK takes it in an interface written by hand, and a test compares four interfaces with the local case `task_files`.

- **`@MediaType`** goes for each file, and is written in the items. Core runs it since v0.40.1.
- **`ordered` is `false`,** because a `Map` promises no order. Core does not read it yet. The files still arrive in the order in which the task gave them.
- **The input is `Map<String, Artifact>`.** `Map<String, byte[]>` there is refused, as a `byte[]` is, because core says where a file is and does not give its content.
- **A file that is null is refused,** in the types when they have a `@Nullable`, and otherwise in the run. Core would take it as a value that is null, and the next task would get a row that is no file.
- **Two files with the same name fail the run** of the task that reads them. A task that returns files and runs once per item gives the next task the files of all items, and core allows a name once per item. The `Map` would keep one of them without an error.
- **An input of one value or one file fails the run when it gets several,** for the same reason. Since #201 it took the first and left the others out without an error. Core refuses rows there when the pipeline is saved, so only a node that runs once per item, a task or a `source_api`, gives several. Both SDKs take the first.

Considered and not chosen:

- **The item in the name of the file,** such as `0/invoice`, when the task before runs once per item. The name would not be the one the task gave, and would change when the map is added or removed.
- **A `List<byte[]>`.** Core needs a key for each file, and a place in a list is not one: it changes when a file before it is left out.
