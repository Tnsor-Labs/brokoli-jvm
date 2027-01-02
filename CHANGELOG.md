# Changelog

All notable changes to the Brokoli JVM SDK are documented in this file.

The format is based on [Keep a Changelog](https://keepachangelog.com/en/1.1.0/),
and this project follows [Semantic Versioning](https://semver.org/).

Every entry names its owner.

## [Unreleased]

### Fixed

- **An input of one file or one value that gets several** --
  @DarzVadckawy. A node that runs once per item gives one for each item.
  The next task read the first and left the others out without an error.
  The run now fails and says how many there were.

- **`@Nullable` on a `byte[]`** -- @DarzVadckawy. With an annotation of
  the type, such as JSpecify's, `@Nullable byte[]` marks the `byte` and
  not the array. It was ignored, so the column or the parameter was
  written as never null. It is now a compile error that says to write
  `byte @Nullable []`. An annotation of the field or the parameter is read
  as before.

- **The name of a task with Georgian letters** -- @DarzVadckawy. It got a
  capital at the start of each word, which Georgian does not have there
  and the Python SDK does not write.

- **The name of a task with Chinese or Arabic letters** -- @DarzVadckawy.
  A Latin letter after a letter that has no upper and lower case is now a
  capital, as in the Python SDK: `导入csv` is `导入Csv`. The rule for task
  names, acronyms included, is written down in JVM-ADR-002.

- **A constant that another processor generates** -- @DarzVadckawy. A
  `@Task` name or a `@Default` with a constant that did not resolve yet
  stopped the compiler with a stack trace. The task's class is now read
  again in the next round, as it is for a type. A constant that does not
  exist gives only javac's own error.

- **A task that declares a checked exception** -- @DarzVadckawy. A
  `@Task` method with `throws IOException`, for example, did not compile,
  and the error was in the class the processor generates. It may now
  declare any exception. When it throws one, the run fails with it as the
  error.

- **The line of an error in a record's field** -- @DarzVadckawy. When a
  field of a record has a type that Brokoli does not have, the compile
  error of the task was on the task's parameter, often in another file. It
  is now on the field. The message is the same. A record that comes from a
  jar has no line, so its error stays on the parameter. So does the error
  of a task class that another processor generates, when the sources have
  no `@Task` of their own.

- **The scripts that copy core's contract and the Python reference** --
  @DarzVadckawy. `core-contract/vendor.sh` took files from core's last
  commit but built core's CLI from the working tree, so a local change in
  core ended up in the reference bundles without an error. It now stops
  and names the change, as `check.sh` and `check-refusals.sh` do.
  `python-reference/vendor.sh` runs the Python SDK from its last commit.
  Both write the commits they used, to `CORE_REF` and `REFS`, which was a
  step of its own, and leave no temporary files behind. A `go.work` in
  core's checkout, which git does not show, no longer changes what they
  build. Three modules also
  ignored `src/test/resources`, and now read it.

- **The encoding of the builder's version file** -- @DarzVadckawy. The
  build copied `brokoli-pipeline.properties` as UTF-8, while Java reads it
  as ISO-8859-1, and said so on every run. It now copies the file in the
  encoding it is read in. The file has only ASCII characters, so the jar
  does not change.

- **A group that starts with a condition** -- @DarzVadckawy. `when` and
  `otherwise` refused a `conditionNode` with no edge into it, also as the
  first node of a group, whose input is the item. The server runs such a
  group, and both other SDKs write it, so the builder does too. Until now
  the group needed another node before the condition. Outside a group a
  condition without an input is still refused.

- **A task over `Rows` in a pipeline** -- @DarzVadckawy. The builder
  wrote the node of a task that takes and returns `Rows` with no
  interface. The server then sent the task no rows and put its result in
  one cell, so the next node got one row with one column, `result`. The
  node now declares an input and a result of rows with unknown columns,
  the same interface the bundle's digest is made from, and the pipeline is
  IR 2.2. Such a task can also run once per item with a `NodeMap`, which
  the builder refused.

- **A reference in a query that no database can bind is refused** --
  @DarzVadckawy. A `${param.name}` or an `${item.name}` inside a longer
  literal, such as `LIKE '%${param.name}%'`, in the query of a
  `sourceDb` or a `migrate` was written, and the server refused the
  pipeline on deploy. One in backticks was deployed, and every run failed.
  The builder now refuses both and says what to write, such as
  `CONCAT('%', '${param.name}', '%')`.

- **The workflows use current GitHub Actions** -- @DarzVadckawy. Every
  job warned about Node 20, which GitHub no longer runs, and the CodeQL job
  about a version that is deprecated in December 2026. `checkout`,
  `upload-artifact`, `setup-python` and `setup-go` are now v7,
  `dependency-review-action` is v5 and `codeql-action` is v4 everywhere.

- **CI downloads less from Maven Central, and waits longer when it is
  refused** -- @DarzVadckawy. The integration builds of
  `brokoli-maven-plugin` used versions of three Maven plugins that no
  other build here uses, and kept them where no cache saves them. Each
  verify job downloaded 89 files for them on every run, and failed when
  Maven Central answered with a 429. They now use the versions of the main
  build and read only the local Maven repository. After a change of a
  `pom.xml` there is no cache yet, so `.mvn/maven.config` lets Maven repeat
  a refused download 6 times, over 105 seconds, instead of 3 times over 30.

- **A mapped `task` that outputs artifacts** -- @DarzVadckawy. The
  builder refused a `task` with a `NodeMap` that outputs an artifact or a
  collection of artifacts. Core runs one since v0.29.0, so the builder
  writes it. Its output has one row per file, and the `map_key` column
  names the item each file came from. An older server refuses it when the
  pipeline is saved. A `@Task` method cannot declare such an output yet
  (#118). `CORE_REF` is now core v0.31.0.

- **One job saves the Maven cache** -- @DarzVadckawy. Every Java job
  saved `~/.m2/repository` under the same key, and the first to finish won.
  That was the one that only compiles the examples, so the cache had 7 MB
  of the 82 MB a build needs, and every other job downloaded the rest
  from Maven Central on every run, which refused some of them with a 429.
  Only `Verify on JDK 17` saves it now, and the other jobs restore it.

- **A zero CPU time or timeout on a `code` node** -- @DarzVadckawy.
  `Code` took a `maxCpuTime` and a `timeout` of zero, and the server
  refused the pipeline when it was saved. Both are now refused while the
  pipeline is built, as a memory limit of zero is. No other node changes:
  a `wait` already refused a zero timeout, and for the rest the server
  reads a zero as not set.

- **The formats and the compression of a `sinkFile`** -- @DarzVadckawy.
  The Javadoc of `SinkFile` said it writes Parquet. Core writes CSV, JSON
  or SQL. Since v0.31.0 it refuses any other format, which it wrote as
  JSON before. It also compresses the file when `compress` is `gzip`, and
  refuses any other compression, where it ignored `compress` before. The
  Javadoc now says so. JVM-ADR-005 now says both SDKs refuse an edge into
  a source when the pipeline is validated.

- **JVM-ADR-005 on a `sinkApi` body with no `"{{rows}}"`** --
  @DarzVadckawy. It said both SDKs leave such a body to the server. Both
  now refuse it when the pipeline is validated, as core does, so the
  ADR says that.

- **CI downloads Maven once** -- @DarzVadckawy. Every job downloaded
  Maven again through the Maven wrapper, because `actions/setup-java@v4`
  keeps only `~/.m2/repository` between runs, and a job failed whenever
  Maven Central did not answer. The workflows use `actions/setup-java@v6`,
  which also keeps the wrapper's Maven in `~/.m2/wrapper/dists`, and the
  snapshot and release workflows use its `cache: 'maven'` in place of
  their own `actions/cache` step.

- **The dependency vulnerability scan** -- @DarzVadckawy. It failed on
  every run: it looked for its suppression file at the repository root,
  not in `.github`, and without the file the CPE Analyzer, which matches
  a jar to its known vulnerabilities, did not start. With the file found
  it scanned every jar in the checkout, most of them the build tools in
  the Maven plugin's integration test repository, and failed on those.
  It now scans the compile and runtime dependencies of the five
  published modules.

- **One set of issue and PR templates** -- @DarzVadckawy. The
  templates of #82 landed on `main` next to the ones `develop` already
  had, so the release would have conflicted on the issue forms' config
  and kept two PR templates whose names differ only in case, which
  collide on a Windows or macOS checkout, and two bug and two feature
  forms. `main` is merged back into `develop`. The bug report and
  feature request forms of `main`, which follow the other Tnsor-Labs
  repositories, replace `develop`'s Bug and Feature forms, the Task form
  stays, and the PR template, now `PULL_REQUEST_TEMPLATE.md`, keeps its
  five sections.

- **New files in core's schema directory** -- @DarzVadckawy. The core
  contract check compared only the files it vendors, and looked for new
  ones only in the fixture directories it vendors, so it passed against
  core's `main` though core added `pipeline-ir-2.3.json` and a fixture
  for it. It now fails, naming the file, for every file in core's
  `docs/schema` that is neither vendored nor in the new `NOT_VENDORED`
  list, and for a line of that list that matches nothing in core. The
  three canonicalization rules this SDK implements are vendored, so a
  change to one of them fails the check too.

- **When the drift jobs run** -- @DarzVadckawy. The READMEs of
  `core-contract/` and `python-reference/` said the drift workflows run
  every Monday, but GitHub runs a scheduled workflow only from the
  default branch, and `main` has no workflows yet, so neither has run.
  They now say the workflows start with the 0.1.0 release, and that until
  then `check.sh` is run against `main` by hand before a PR that moves a
  pin. CONTRIBUTING lists it with the other consequences of `main` being
  the default branch.

- **An upsert into the URI of a ClickHouse database** -- @DarzVadckawy.
  `sinkDb` and `migrate` refuse it, because ClickHouse has no upsert.
  Before, the builder wrote such a pipeline, and the server refused it on
  deploy or, for a `migrate`, each time the node ran. A database the
  server does not write to yet, such as Snowflake, is left to the server,
  as both SDKs leave it, so this SDK does not refuse it once the server
  takes it. A connection is not checked, since only the server knows its
  database.

- **Item references where the server puts them** -- @DarzVadckawy. A
  mapped `sourceApi` refuses an `${item...}` reference anywhere but the
  path or query of a full URL, a header or parameter value, or a value of
  a JSON body, as core refuses it when it saves the pipeline: in the
  URL's scheme, host, port or fragment, in a URL with no scheme and host,
  in a header, parameter or JSON field name, in a text body, and in any
  other option. Before, the builder wrote such a pipeline and the server
  refused it on deploy.

- **One exception type for a refused migrate** -- @DarzVadckawy.
  For a partitioned copy that is not an upsert on the partition column
  into an existing table, `migrate` throws a `PipelineException`, as it
  does for a refused edge, a node key in use or a value with no JSON form.
  Before, that refusal alone was an `IllegalArgumentException`, so one
  call could throw two types for the pipelines core refuses.

- **Bundles over core's caps** -- @DarzVadckawy. `brokoli:bundle` and
  `Pipeline.task` refuse a bundle that core would refuse on upload: more
  than 10000 tar entries, directories included, more than 64 MiB of
  files, or an archive over 64 MiB. The message names the cap, the
  bundle's size or entry count, and the five largest files or the five
  directories with the most entries, where before `mvn package` wrote the
  bundle and the upload failed. The plugin deletes a bundle it refused
  while writing it.
- **Errors from the generated entry methods** -- @DarzVadckawy. A task
  that returns NaN or an infinity in a `double` or `float` fails with the
  value's path, such as `result[3].score is NaN, expected a finite
  number`, where before the harness refused it with no path. The generated
  class writes `java.lang.String` and `java.lang.Object`, so a class named
  `String` or `Object` in the task's package no longer stops it compiling.
  A nested `Tasks.Inner` and a top-level `Tasks_Inner`, which both give
  `Tasks_Inner_BrokoliTasks`, get one compile error naming both, where
  before the second failed with `Attempt to recreate a file`.
- **Nullable map keys, rows and ports, and generic records** -- @DarzVadckawy.
  The task processor refuses a map with `@Nullable` keys, whose keys a
  Brokoli map never has, where before it dropped the annotation. A
  `@Nullable` row type, `List<@Nullable Reading>`, is written as a nullable
  row, as the Python SDK writes `list[Optional[Reading]]`, where before the
  row was written as non-null. `@Nullable` input rows and a `@Nullable`
  result are refused, because the input rows are never null and a task
  with nothing to return returns no rows. A generic record is refused with
  a message that names the record and its type parameters, where before it
  named a type variable as having no Brokoli type.
- **One edge for an input given twice** -- @DarzVadckawy. A node whose
  input is given twice, such as `p.task(Scores.class, "score", rows, rows)`,
  gets one edge from it, as the Python SDK's `_add_edge` and the TypeScript
  SDK's `edge` write it. Before, the pipeline had the same edge twice, so
  its IR and digest differed from the Python SDK's.

- **A pipeline that starts with a `code`, `bash` or `wait`** -- @hc12r.
  `Pipeline.validate()` said such a pipeline has no source. Core accepts
  it since v0.32.0, so `validate()` does too, if no edge leads to the
  node. An older server refuses it when the pipeline is saved.

- **A pipeline that starts with a `task`** -- @hc12r. `validate()`
  reported it. Core accepts it since v0.32.1 when the task's method takes
  no dataset, so `validate()` does too. A task that takes one and has no
  edge into it is still reported.

- **A `join` or `contract_gate` with a wrong number of inputs** --
  @DarzVadckawy. The builder wrote a `join` with a third input, a `join`
  of a node with itself and a `contract_gate` with a second input, and
  the server refused the pipeline when it was saved. In a group the
  server saved it, and the run ignored the extra input. The call that
  draws the extra edge is now refused, and `validate()` reports a
  `contract_gate` with no input.

- **A `condition` the server refuses from IR 2.1 on** -- @DarzVadckawy.
  A pipeline with a branch, a group or a task's interface is IR 2.1 or
  later. There the server refuses a `condition` without exactly one
  input, one with a blank expression, and an edge from one that is not a
  branch, and `validate()` reported none of them. It reports them now. A
  second input is refused on the call that draws it, in every IR version
  and in a group, because the run ignored it without an error.

- **Branches of a group that meet in a `contract_gate`** --
  @DarzVadckawy. An item takes only one branch of a `condition`, so both
  branches can lead to one `contract_gate`, and core runs that. The
  builder counted both edges and refused the second. In a group with a
  branch it now writes them. In a group without one, a second input of a
  `contract_gate` or a `condition` is still refused, when the group is
  added.

- **The Javadoc of a `sourceApi`'s `sourceType`** -- @DarzVadckawy. It did
  not say that the server refuses a name it has no fetcher for, nor that
  core v0.34.1 has only `rest`. It does now. The builder still writes any
  name, as both other SDKs do, and JVM-ADR-005 says why.

### Changed

- **The error for a task file of another processor version** --
  @DarzVadckawy. It said only `has no "effects" text`. It now says to run
  a clean build with `brokoli-task-processor` in the same version as the
  `brokoli-maven-plugin` or `brokoli-pipeline` that reads the file.

- **The map of a task node is one of its options** -- @DarzVadckawy.
  `p.task(Scores.class, "score", NodeMap.over(customers))` is now
  `p.task(Scores.class, "score", TaskNode.options().map(NodeMap.over(customers)))`,
  as a `sourceDb` and every other node with a map has it.

- **`python-reference/` is now checked against brokoli-sdk 0.16.0 and
  brokoli-typescript 0.5.0** -- @DarzVadckawy. Both let a group start with
  a condition, and `python-reference/local/` now has such a group, whose
  branches meet in a `union`. The builder renders it byte for byte as the
  Python SDK does. The SDKs now also have tasks with several outputs and
  inputs, which the builder does not write yet.

- **CI runs the end-to-end test and the benchmarks on core v0.40.1** --
  @DarzVadckawy. They ran on core v0.22.1, which sends a binary column to
  a task as text. Core sends bytes since v0.34.0, and the Javadoc and the
  README name that version. The end-to-end test now reads three values from
  a SQLite `BLOB` column: every byte value, bytes that are valid text, and
  an empty one. It passes them through a task over `Rows` and a task over
  records, and checks the bytes the server stores. It also passes a
  `Duration` from one task to the next, in rows and as one value, which
  core runs since v0.40.0.

- **`CORE_REF` is now core v0.40.1** -- @hc12r, @DarzVadckawy. The
  vendored IR 2.3 schema gains `when_paused` on a dependency rule. The
  refusal cases now cover a node with too many inputs in a group, which
  core refuses since v0.33.0. A `call` or a `wait` in a group and the
  transform of a plugin work since that version too, and the Javadoc and
  the README say so. Core v0.34.2 writes to Oracle, which the README said
  it does not. The vendored bundle schema now says how core reads
  `requires`, and the IR 2.3 schema has `overlap` and the names of a
  task's outputs and inputs on an edge. The Javadoc and the README say
  which version a task that returns a `Duration` needs, and that a changed
  incremental `migrate` copies everything once more since v0.40.1, if it
  ran on that version before the change.

### Added

- **A task that returns several files** -- @DarzVadckawy. A `@Task`
  method may return a `Map<String, byte[]>`, alone or as a component of
  the record of outputs: several files, each with its name. `@MediaType`
  goes for each of them, which needs a server v0.40.1 or newer. Another
  task takes them as an `@Input Map<String, Artifact>`.

- **A task that returns a file or one value** -- @DarzVadckawy. A
  `@Task` method may return a `byte[]`, which the server stores as a
  file, or one value, such as a `long` or a `String`. Until now this
  needed a record with one component. `@MediaType("application/pdf")`, on
  the method or on a `byte[]` component of the record of outputs, says
  what the file is, and the server stores the file with it. A text that
  is not a media type is a compile error, and so is the annotation on
  what is not a file.

- **A task with several outputs and inputs** -- @DarzVadckawy. A `@Task`
  method that returns a record has an output for each component: rows, a
  file (`byte[]`) or one value. A parameter with `@Input` is one more
  input: rows, one value, or a file, which comes as an `Artifact` that
  says where it is. `Nullable` makes an output one that may be left out,
  and an input one that may have no edge. A task with one input and one
  output is written as before. In a pipeline, `parts.output("refunds")`
  is one output of a task, and a task takes its inputs in the order of
  its parameters or by name, with `TaskNode.options().input(...)`. They
  need a server v0.37.0 or newer.

  A `task` node now takes one node for each input, as in both other SDKs.
  Before, the builder let two nodes into the one input of a task, and the
  server gave it the rows of only the first. A `union` makes one input of
  several nodes.

- **Retries of a `call`, and steps that stand alone** -- @DarzVadckawy.
  `Call` has `retries` and `retryDelay`: the server runs the called
  pipeline again when its run fails, each time as a new run. `validate()`
  takes a `bash`, a `dbt` and an action of a plugin with no edge beside
  other nodes, as it takes a `migrate` and a `call`. Both need a server
  v0.37.0 or newer. On an older one each retry fails at once, and a
  pipeline with such a step is refused.

- **Whether the runs of a pipeline may overlap** -- @DarzVadckawy.
  `Pipeline.builder(name).overlap(...)` says what a new run does while
  another run of the pipeline has not ended. With `Overlap.WAIT` it starts
  when the runs before it have ended, and with `Overlap.SKIP` it does not
  run. `Overlap.ALLOW`, the default, is not written, so a pipeline that
  does not use it keeps its digest. The other two need a server v0.37.0 or
  newer: an older one refuses the pipeline.

- **A bundle says which Java its classes need** -- @DarzVadckawy. A task
  compiled for Java 21 failed on a server with Java 17 when its class was
  loaded, with an error about class file versions. The payload of such a
  bundle now has `requires`, `>=21`, and a server v0.36.0 or newer fails
  the step before the task starts, with both versions in the error. Only
  the project's own classes count, not the ones in its dependencies nor
  those under `META-INF/versions`, which Java reads only in a jar. The
  bundle of classes for Java 17 or older is the same as before.

- **A dedup policy, a part size and plugin actions** -- @DarzVadckawy.
  `SinkDb.dedupPolicy` and `Migrate.dedupPolicy` say which row an upsert
  writes when several have the same key columns: `DedupPolicy.LATEST`, the
  server's default, `FIRST`, or `FAIL`, which fails the run. SQLite only
  knows `LATEST`, so another one for an upsert into the URI of a SQLite
  database is refused while the pipeline is built. `SinkFile.partSizeMb`
  sets the size of the parts a file on S3 or Azure is sent in, from 5 to
  1024 MiB. `Plugin.action` adds a node that does something with or
  without an input, and `validate()` lets a pipeline start with one. All
  of it needs a server v0.34.2 or newer.

- **Retries, a timeout and limits on a task node** -- @DarzVadckawy. The
  server stops a task after 30 seconds unless its node has a timeout, and
  the builder could not set one, so a longer task always failed.
  `p.task(Scores.class, "score", TaskNode.options().timeout(...))` now
  takes a node key, retries, a retry delay, a timeout, a pool, and limits
  for memory and CPU time. The memory limit is the most the task's JVM
  may use for its heap.

- **What a task does besides its output** -- @DarzVadckawy. The bundle of
  every task said `pure`, so the server could start a task that makes a
  payment twice. `@Task(effects = Effects.NON_IDEMPOTENT)` has a run start
  the task once. With `Effects.IDEMPOTENT_WITH_KEY` the server may start it
  again, and `Effects.idempotencyKey()` returns a key that is the same each
  time in the run, or throws when there is none. A task that does not say
  stays `pure`. Needs a server v0.35.1 or newer.

- **Execution profiles for a `sourceApi`** -- @DarzVadckawy.
  `SourceApi.profile` takes `ExecutionProfile.publicApiSafe()`,
  `highThroughput(20)` or `strict()`, the three both other SDKs have, and
  writes the same values: the timeout, the retries, how many requests run
  at once and in a second, and the checkpoints. A value set on the node or
  on the pagination wins. `strict()` is refused without a pagination, and
  when it runs more than one request at once with a pagination that is not
  `offset` or `numbered`. With those others it needs a server v0.34.2 or
  newer: an older one takes the pipeline, and then every run fails.

- **Descriptions and open records in a dataset schema** -- @DarzVadckawy.
  `DataType.description` and `RecordField.description` write a text that
  says what a column or a field is, and `DataType.openRecord` writes a
  record that may have fields it does not declare. Both other SDKs could
  write them already. `python-reference/local/` has a pipeline with all
  three, and the builder renders it byte for byte as the Python SDK does.

- **A `sourceApi` that reads one value or a file** -- @DarzVadckawy.
  `SourceApi.scalar("meta.total")` starts the options of a `source_api`
  that reads one value from the body, or the whole body without a path,
  and `SourceApi.artifact()` those of one that stores the body as a file.
  Both other SDKs have them as a `response` option. Here each is a type of
  its own, so a records path, a pagination, a schema or a profile, which
  only a dataset can have, does not compile.

- **Bytes in a `Row`** -- @DarzVadckawy. `getBytes` reads a column that
  holds bytes, such as a PostgreSQL `bytea`, and `Row.of` and `with` take a
  `byte[]` as the value of a column. Until now a task had to take apart
  the object the server sends for such a value. The other getters say that
  the column has bytes and name `getBytes`. It needs a server v0.34.0 or
  newer: an older one sends such a column as text and loses some of the
  bytes.

- **Dependencies, default parameters, a pipeline that is not enabled, and
  nodes of a plugin** -- @DarzVadckawy. `dependsOn` also takes a
  `Pipeline` and a `Dependency`: `Dependency.gate("rates")` holds the
  pipeline back, with a state and a time limit, and
  `Dependency.trigger("orders")` starts it. Each call now adds to the ones
  before, where it replaced them. A pipeline that depends on itself or on
  another more than once is refused. `params` sets the default values of
  `${param.name}`, and `enabled(false)` deploys a pipeline that waits to be
  enabled. `Pipeline.plugin(name, options)` adds a node that a plugin on
  the server provides, such as `Plugin.source("source_acme", "orders")`.
  `whenPaused` needs core v0.31.0. The Javadoc of `dependsOn` now says
  that a server older than v0.32.0 accepts only the id it gave a pipeline.

- **The Python reference for dependency rules and plugin nodes** --
  @DarzVadckawy. `python-reference/` now has the `dependencies` pipeline,
  with the rendering and digest the Python SDK gives it: dependencies with
  a state, a time limit and a trigger, default parameters, a pipeline that
  is not enabled, and two nodes of a plugin. No other rendering changed.

- **A pipeline that runs another one** -- @DarzVadckawy.
  `Pipeline.call(name, options)` adds a `call` node, which runs another
  pipeline as a step and waits for it to succeed:
  `Call.pipeline("load-orders").params(Map.of("batch", 20261014))`. It
  needs core v0.26.0. An edge into a `call`, and one with no edge beside
  other nodes, need v0.32.0. `onNodeFailure` sets the hook the server
  calls when a node fails after its retries, which needs v0.20.0.
  `SinkFile` has the options of an SQL file: `table`, `dialect`,
  `createTable` and `batchSize`.

- **The Python reference for the `call` node** -- @DarzVadckawy.
  `python-reference/` now has the `call` pipeline, with the rendering and
  digest the Python SDK gives it: a `call` with parameters, the
  `on_node_failure` hook and a `sink_file` that writes SQL. No other
  rendering changed.

- **Copies of only what changed** -- @DarzVadckawy. `Migrate` has the
  options for incremental copies, change data capture, new columns,
  deleted rows and refused rows, with the names of both SDKs:
  `cursorColumn`, `cursorNullPolicy`, `cdcMaxBatch`, `driftPolicy`,
  `deletePolicy` and `routeRejects`. `cdc("public.orders", "id")` takes
  the source table and the key columns, which it cannot do without. The
  combinations both SDKs refuse are refused while the pipeline is built,
  and so are a `cdc` and a delete policy into the URI of a ClickHouse
  database, which has no upsert. All of it needs core v0.29.0: an older
  server ignores the options and copies everything.

- **The Python reference for the new `migrate` options** --
  @DarzVadckawy. `python-reference/` now has the `migrate_changes`
  pipeline, with the rendering and digest the Python SDK gives it. It
  copies new rows by a cursor column in one node and follows a table's
  changes in another. No other rendering changed.

- **Pipelines that make pipelines** -- @DarzVadckawy.
  `Pipeline.applyPipelines(name, input, options)` adds an
  `apply_pipelines` node, which creates, updates and retires pipelines to
  match its input: a row for each, with its `key` and its definition.
  `ApplyMode.REVIEW`, the default, leaves the changes to a person, and
  `ApplyMode.AUTO` makes them. `maxPipelines`, `maxNodes`, `allowEmpty`
  and `runOnInputChange` are written as both SDKs write them. A second
  such node, one in a group and one with two inputs are refused while the
  pipeline is built, as core refuses them. It needs core v0.30.0.

- **The Python reference for pipelines that make pipelines** --
  @DarzVadckawy. `python-reference/` now has the `apply_pipelines`
  pipeline, with the rendering and digest the Python SDK gives it. No
  other rendering changed.

- **The newest file, moving it after the read, and sinks that run once per
  item** -- @DarzVadckawy. `SourceFile.pick(FilePick.NEWEST)` makes the
  file name in the path a pattern and reads the file modified last among
  those that match. `SourceFile.afterRead(AfterRead.moveTo("archive/"))`
  moves the file once every node of the run has succeeded. `SinkFile`,
  `SinkDb` and `SinkApi` take a `map`, and `NodeMap.groupBy("region")`
  makes one item of each value of a column: one file, upsert or request
  per region. What core refuses for them is refused while the pipeline is
  built, and so is a mapped sink with another input than the node its map
  is over, whose rows core would not write. An `${item...}` reference in a
  sink without a map is now refused too, as core does. All of it needs core
  v0.29.0: an older server refuses a mapped sink, and does not read the
  pick and the move.

- **The Python reference for files and mapped sinks** -- @DarzVadckawy.
  `python-reference/` now has the `files_and_sinks` pipeline, with the
  rendering and digest the Python SDK gives it: a `source_file` with a
  `pick` and an `after_read`, and a `map` on each of the three sinks. It
  pins brokoli-sdk 0.13.0. No other rendering changed.

- **A check of the refusals copied from core** -- @DarzVadckawy. The
  builder refuses many pipelines core refuses, and each rule is copied by
  hand, so nothing said when a newer core changed one.
  `core-contract/check-refusals.sh` runs a pipeline the builder refuses
  and one it accepts for each rule through core, on every PR against the
  pinned core and every Monday against core's `main`, and fails for each
  case on which core and the builder disagree.

- **Groups that run once per item** -- @DarzVadckawy.
  `Pipeline.group(name, Group.options(map), body)` runs the nodes its body
  adds once per item of a collection, and makes its output from every
  item's output as `Collect.UNION`, `NONE` or `LIST` says, as both SDKs'
  `group(...)` do. The group is written with its nodes and their edges
  under it, and a pipeline with a group is IR 2.3. An edge between a node
  of a group and a node outside it is refused where it is drawn, a node
  of a group that runs once per item and is not a group where it is
  added, and a group whose nodes do not start at one node and end at one
  node when its body ends, as core refuses them. A group that is refused, or
  whose body throws, leaves the pipeline as it was. The `group` pipeline
  of `python-reference/` renders byte for byte as the Python SDK renders
  it.

- **IR 2.3 from core and the SDKs** -- @DarzVadckawy. `core-contract/`
  now pins core's `main`, with `pipeline-ir-2.3.json`, the IR of a
  mapped group, and core's golden of one, and `python-reference/` pins
  both SDKs' `main`, with the `group` pipeline and the rendering and
  digest the Python SDK gives it. The builder's output is checked
  against the 2.3 schema, which accepts every version the builder writes,
  so `pipeline-ir-2.2.json` is no longer vendored.

- **Publishing to Maven Central** -- @flaviomartil. A `release` Maven
  profile signs artifacts with `maven-gpg-plugin` and publishes them
  with `central-publishing-maven-plugin`, and the `release.yml` and
  `publish-snapshots.yml` workflows drive it from a `v*` tag and from
  pushes to `develop` and `main`. The snapshot publish job is skipped
  until the four Central and GPG secrets are configured, so those
  pushes stay green in the meantime.

- **A body for a `sinkApi`** -- @DarzVadckawy. `SinkApi.body` takes a
  JSON value that each request sends, with the batch's rows in place of
  each value `"{{rows}}"`, written as `body_template` as the Python SDK
  writes it. A body with no such value, which core refuses because its
  requests would send none of the rows, is refused while the pipeline is
  built. Before, a body could be written in Python but not in Java.

- **Whole-pipeline checks and cycles** -- @DarzVadckawy.
  `Pipeline.validate()` lists what core refuses that depends on the whole
  pipeline: no node, no source, or a node other than a `migrate` with no
  edge in a pipeline of more than one node, as both SDKs' `validatePipeline`
  does. An edge that would close a cycle, a self-loop included, is refused
  where it is drawn, naming the cycle, as core refuses a pipeline with one.

- **Nodes that run once per item** -- @DarzVadckawy. A `code`,
  `sourceDb`, `sourceApi` or `task` node with a `NodeMap` runs once per
  row of another node's output, or of zipped collections, and its query
  or request reads the item's columns as `${item.id}`. The node gets an
  edge from each collection, and that edge into a mapped source is taken
  as core takes it. A map core cannot read, an `${item...}` reference in
  a node that runs once, a mapped `sourceApi` that checkpoints or paces
  several items at once, and a mapped `task` with no input port are
  refused while the pipeline is built. The `node_map` pipeline of
  `python-reference/` renders byte for byte as the Python SDK renders it.

- **migrate and dbt nodes, and the edges the server refuses** --
  @DarzVadckawy. `migrate` copies the rows a query returns from one
  database into a table of another, and its `partition`, made with
  `MigratePartition.numeric` or `MigratePartition.date`, splits the copy
  into ranges core runs in parallel; a partition core refuses, or a
  partitioned copy that is not an upsert on the partition column into an
  existing table, is refused while the pipeline is built. `dbt` runs one
  of the commands core runs, and its `vars` given as a map are written as
  the Python SDK writes them. An edge out of a sink, a `notify` or a
  `migrate`, or into a source, a `dbt` or a `migrate`, is refused on the
  line that draws it, as core refuses it on deploy. The
  `migrate_dbt_options_standalone` and `wait_contract_source_first`
  pipelines of `python-reference/local/` render byte for byte as the
  Python SDK renders them.
- **Paginated HTTP sources and references** -- @DarzVadckawy.
  `SourceApi.pagination` reads an endpoint page by page, made with
  `Pagination.offset`, `cursor`, `numbered`, `nextLink` or `linkHeader`,
  each with the fields the server needs for it, and a field of another
  strategy is refused. A pagination's `execution` sets how many requests
  run at once, how many go out in a second, how often the node saves
  where it is and how a page is retried. `Interpolation.secret`, `param`,
  `variable` and `env` write `${secret.name}` and the like as a `String`,
  with the name checked as the Python SDK checks it. The `api` pipeline of
  `python-reference/` renders byte for byte as the Python SDK renders it.
- **Wait and contract gate nodes** -- @DarzVadckawy. `wait` parks the
  run until a file exists, a URL returns a status, the data interval
  ends or another pipeline's latest run succeeded, made with
  `Wait.fileExists`, `Wait.http`, `Wait.intervalElapsed` and
  `Wait.pipeline`, each with the field the server needs for it. Its poll
  interval, timeout and offset take a `Duration`, written as the Python
  SDK writes a number of seconds, or a Go duration such as `"4h"`,
  written as given. A duration that is not Go's syntax, and a poll
  interval or timeout that is not positive, are refused while the
  pipeline is built, where core refuses them when the node runs.
  `contractGate` enforces an actually-fine contract given as a map, and
  refuses one without `ir_version`, `contract`, `input` or `rules`.
- **Conditional routing and union** -- @DarzVadckawy. `conditionNode`
  adds a `condition` node, whose `when` and `otherwise` draw the branches
  its input's rows go down when its expression holds and when it does not,
  written as `"condition": true` and `false` edges at IR 2.1. `union`
  appends the rows of two or more nodes' outputs. A union of one input
  does not compile, and one of the same input twice is refused, as core
  refuses both. The routing rules the
  Python SDK checks are checked on the call that breaks one, with the
  node ids in the message: a condition that routes branches has exactly
  one input, a non-blank expression and only branch edges, no condition is
  upstream or downstream of it, and a branch target is not a condition
  and has no other input. The `branch` pipeline of `python-reference/`
  renders byte for byte as the Python SDK renders it.
- **Dataset schemas** -- @DarzVadckawy. `sourceApi`, `sourceDb` and
  `sourceFile` take a `schema`, the columns of the rows they read, made
  from `DatasetSchema`, `Column`, `DataType` and `RecordField` and written
  as core's `brokoli.dataset-schema/v1`. Each column type has a factory,
  and a union, which core refuses in a dataset schema, has none. When both
  inputs of a `join` declare a schema, or are joins that wrote one, the
  join writes the schema of its output as the Python SDK derives it, and
  refuses a key that is not a column of its side's schema, keys whose
  types differ, and a right column its collision policy cannot name, each
  with a message that names the join and the columns. The `dataset_schema`
  and `dataset_schema_join` pipelines of `python-reference/` render byte
  for byte as the Python SDK renders them.
- **HTTP, code and notify nodes** -- @DarzVadckawy. `sourceApi` reads
  the records an HTTP endpoint returns as a dataset, `sinkApi` sends its
  input's rows to one in batches, `code` runs a Python or TypeScript
  script on its input, and `notify` sends a message to a webhook or to
  Slack, each written with the keys, order and values of the Python SDK,
  including the `_schema_hint` of a `source_api`. A script's language and
  a message's type are enums. `Code.python` and `Code.typescript` start a
  script with the runtime option its language takes, `Notify.slack` is the
  only type that takes a channel, and `basicAuth` sets a user with its
  password. A `sinkApi` writes no body, which core does not read.
- **Database, join and quality check nodes** -- @DarzVadckawy. `sourceDb`
  reads the rows a query returns, `join` joins two inputs on a key column of
  each, `qualityCheck` checks its input against rules given as maps, and
  `sinkDb` writes its input to a table, each written with the keys, order
  and values of the Python SDK, including the `_schema_hint` of a
  `source_db`. A join's type and collision policy and a sink's write mode
  are enums. `Join.on(left, right)` names a key on each side, and a name
  holding `=` is read whole. `rightAlias` sets the alias collision policy
  and `upsert` the upsert mode with its key columns, so an alias policy
  without an alias, an alias with another policy, and an upsert without key
  columns cannot be built. The `data` and `join_collision_alias` pipelines
  of `python-reference/` render byte for byte as the Python SDK renders
  them.
- **How we work** -- @DarzVadckawy. Issues open with one of three forms,
  Feature, Bug or Task, which set the issue's type and ask for the
  problem, the approach, what done means and what is out of scope; the
  bug form also asks for the steps, the expected and actual result and
  the JDK. A blank issue is no longer offered. The PR template has the
  five sections every PR fills in. CONTRIBUTING now covers setting up
  JDK 17, 21 and 25, running one test, annotation processing in IntelliJ
  and VS Code, what each label means, the triage rule, PR size, and why
  `main` stays the default branch. The forms and the template take effect
  with the next release, because GitHub reads them from `main`.
- **Shared node options** -- @DarzVadckawy. `WithNodeOptions` gives the
  options of every node type `nodeKey`, `retries`, `retryDelay` and
  `timeout`, and `WithPool` adds `pool`, so a new node type gets them by
  implementing one interface and writing `node(NodeOptions)`. `SourceFile`,
  `SinkFile` and `Bash` implement `WithPool`, and `Transform` implements
  `WithNodeOptions` alone, as it runs in no pool. The methods and what they
  write are unchanged.
- **Local Python reference cases** -- @DarzVadckawy.
  `python-reference/local/` holds pipelines the differential suite does
  not cover yet, written with the Python SDK, and what the Python SDK
  prints for each at the commit in `REFS`: an SLA with no time zone next
  to a schedule in UTC, a retry delay and a timeout without retries, and
  a node key equal to the id the next node would get. `check.sh` runs
  them with the suite's fixtures, so the PR check and the weekly drift
  job cover them too. `brokoli-pipeline`'s tests build the three with the
  pipeline builder and check that each renders and digests byte for byte
  as the Python SDK does.
- **Pipeline settings, node options and `bash`** -- @DarzVadckawy. A
  pipeline takes its schedule and schedule time zone, catch-up, SLA,
  `depends_on`, webhook and its `on_start`, `on_success` and `on_failure`
  hooks, and every node takes a node key, retries with their backoff, a
  retry delay, a timeout and a pool, as the Python SDK writes them. A
  timeout and a retry delay are a `Duration`, written as the seconds and
  milliseconds the server reads, and the SLA is a `LocalTime` and a
  `ZoneId`. `bash` adds a `bash` node. `sourceFile` and `sinkFile` take a
  connection, and `sinkFile` a compression. The `options` and `bash`
  pipelines of `python-reference/` render byte for byte as the Python SDK
  renders them. The builder refuses a node key the Python SDK refuses or
  another node already has, catch-up without a schedule, a delay or
  timeout finer than the server reads, an SLA with seconds, and a time
  zone that is not an IANA one.
- **Pipeline builder** -- @DarzVadckawy. `brokoli-pipeline`'s `Pipeline`
  builds a pipeline with `sourceFile`, `transform`, `sinkFile` and `task`
  nodes, each taking a record of its options, and draws edges with `then`.
  `toJson()` is the IR with the keys and values the Python SDK writes,
  `render()` its canonical rendering and `digest()` its `sha256:`. The
  `minimal` pipeline of `python-reference/` renders byte for byte as the
  Python SDK renders it. A `task` node names a `@Task` method by class and
  method name. The pipeline packages its task project into the same bundles
  the Maven plugin writes, references the task's bundle by digest, and adds
  the task's parameters to the pipeline's. The end-to-end test now builds
  its pipeline this way and uploads the pipeline's own bundle. A
  `transform` refuses a rule value with no JSON form, naming where it is,
  and a `rename` without a mapping. `brokoli-bundle`'s `TaskBundle` now
  gives its digest, interface and parameters.
- **Python reference** -- @DarzVadckawy. `python-reference/` holds the 13
  pipelines of the cross-SDK differential suite, written with the Python
  SDK, and the canonical rendering and digest the Python SDK gives each,
  pinned to the SDK commits in `REFS`, for the pipeline builder to be
  checked against. The PR check runs them again at the pins, and a weekly
  job against the SDKs' `main` reports drift. `core-contract/` now also
  holds core's `pipeline-ir-2.2.json`.
- **Benchmarks** -- @DarzVadckawy. CI reports, on JDK 17 against core
  v0.22.1, the cold start of a no-op task over 30 runs next to a Python
  no-op on the same `task` node path, its first attempt with an empty
  harness cache, the peak RSS of each harness, 1M rows through the SDK
  task, a raw `Map` task and a Python task with their duration and peak
  RSS, and a JMH run of 100000 rows through records and `Rows`, each
  against a raw `Map` task that returns the same rows. The numbers go in the
  job summary and an artifact, next to the targets in #3. Nothing fails the
  build on them yet.
- **End-to-end test on core** -- @DarzVadckawy. CI downloads core's
  v0.22.1 release, checks its sha256, and starts it. On JDK 17, 21 and 25
  a task project is built with `brokoli-maven-plugin`, its bundle is
  uploaded, and a pipeline that reads two rows into the task runs. The test
  checks the rows the task returns, which come from its input, a run
  parameter and a resource in the bundle. A run that does not finish within
  120 s fails with its last status, and CI prints core's log when a job
  fails or is cancelled.
- **Task bundles** -- @DarzVadckawy. `brokoli-maven-plugin`'s `bundle` goal
  writes one task-bundle/v2 archive per `@Task` method when the project is
  packaged, and attaches it as `<finalName>-<method>.tar.gz` so `install`
  and `deploy` publish it. A bundle holds the project's classes and
  resources and its `compile` and `runtime` dependency jars under `lib/`,
  and its manifest names the task's display name, its generated entry
  method, the builder and the digest of the task's interface. The tar is
  byte for byte what core's `brokoli bundle jvm` writes for the same files,
  long and non-ASCII paths included. The goal refuses a project with no
  task file, two dependency jars with the same file name, two tasks with
  the same method name, a resource named `manifest.json` at the root, a
  path that would be both a file and a directory, and symbolic links. `brokoli-bundle` holds the
  packaging, for builds other than Maven.
- **Pinned core contract** -- @DarzVadckawy. `core-contract/` holds the
  copies of core's schemas and fixtures the tests use, now including
  `task-bundle-v2.json`, and reference bundles made by core's own
  `brokoli bundle jvm`, all pinned to the core commit in `CORE_REF`. The
  PR check compares them with core at that commit, so it fails only when
  a copy was edited by hand. A weekly job compares them with core's
  `main`, so it fails when core has moved on. The reference bundles cover
  long paths and non-ASCII names, which Go's tar writes with the USTAR
  prefix field and PAX headers. The copies include core's canonical
  rendering vectors, the cross-SDK cases for how a document is written
  before it is hashed, and the expected interface and parameters digest
  of every differential vector. Two Python bundles, a no-op and one that
  keeps the paid rows, are built with core's own `taskbundlev2.Assemble`
  for the benchmarks to compare a JVM task with a Python one.
  `bundles/limits.json` holds the caps core puts on an uploaded bundle:
  its size, the total size of its files and its number of entries, each
  checked against core's own `taskbundlev2.Extract` at the cap and one
  over it. `dataset-schema-v1.json` and its positive and negative cases
  are there too, the contract of the `schema` a source declares and a
  join derives.
- **Same task file on every JDK** -- @DarzVadckawy. A `float64` in the task
  file is written as the shortest text that reads back as the same number,
  in the form RFC 8785, Go and JavaScript use (`1e+23`, `5e-324`), so a
  JDK 17 build and a JDK 21 build of the same task give the same file.
  Before, JDK 17 wrote `1e23` as `9.999999999999999E22`.
- **Strict lint builds** -- @DarzVadckawy. The README shows the compiler
  arguments for a build with `-Xlint:all -Werror`: `-Xlint:-processing`,
  because the processor leaves `@Task` and `@Default` unclaimed so other
  processors still see them. Tests keep both behaviours in place.
- **Generated entry method** -- @DarzVadckawy. For every class with tasks
  the processor generates `<Class>_BrokoliTasks`, with one entry method
  per task that core's JVM harness calls with its `Map` of input rows and
  run parameters. It reads them into the method's types, in the tagged
  form core uses for decimals, timestamps, durations and bytes, ignores
  run parameters the task does not declare, and writes back what the task
  returns. A value of the wrong form is refused with a message naming
  where it is, such as `input[3].amount`. The task file names each entry
  method in its new `entrypoint` field. `Row.getDecimal` reads a tagged
  decimal exactly, and a plain number through its decimal text.
- **Task processor** -- @DarzVadckawy. `brokoli-task-processor` checks
  every `@Task` method at compile time and writes its task interface and
  pipeline parameters to `META-INF/brokoli/tasks/<class>.json`. It maps
  the same types as the Python SDK's inference, writes the range of an
  `int` or `float` so core refuses a value the task cannot hold, reads
  `@Default` values into the form core validates, and treats any annotation
  named `Nullable` as nullable. It refuses with a compile error a method or
  type it cannot describe, a record or enum the task's package cannot
  reach, and text that is not valid Unicode. A task whose types another
  processor generates is read again in the next round. Its output matches
  core's cross-SDK differential vectors, and every task file the tests
  write validates against core's `task-interface-v1.json`.
- **Task API** -- @DarzVadckawy. `brokoli-task` has `@Task` to mark a
  task method, `@Default` to make a task parameter optional, and `Row` and
  `Rows` for rows whose schema a task does not declare. A row holds only
  values the harness can write as JSON, and `Row.of` and `with` refuse any
  other value, naming the column and the path inside it. `getDouble` reads
  a whole number, because the JVM harness decodes one as a `Long`, but
  refuses a `Long` it would round. Every typed getter names the column
  when its value is missing, null or of another type, and a stream of rows
  ends in `Rows` with `Rows.toRows()`. `@Task` and `@Default` take effect
  once the annotation processor lands. The javadoc jar is built, and a
  public type or member without Javadoc fails the build.
- **Architecture decision records** -- @DarzVadckawy. `docs/adr/` holds
  the decisions that only concern the JVM SDK, in core's format, starting
  with JVM-ADR-001 on the task API.
- **Maven build and CI** -- @DarzVadckawy. A Maven reactor with two
  modules, `brokoli-task` (the task API, with no dependencies, enforced by
  the build) and `brokoli-pipeline` (authoring and packaging), built for
  Java 17. The Maven wrapper pins Maven 3.9.11 and checks its sha256. CI
  runs `./mvnw verify` on JDK 17, 21 and 25.
