# brokoli-jvm

The Brokoli SDK for the JVM. It lets you write Brokoli tasks in Java (and other JVM languages), package them as `jvm` task bundles, and build pipelines that compile to Brokoli IR.

## Start here

- [Quickstart](docs/quickstart.md): build a pipeline and run it on a local core.
- [Recipes](docs/recipes.md): copyable examples for the common node shapes.

It is not usable yet. The design is core's [ADR-036](https://github.com/Tnsor-Labs/brokoli/blob/main/docs/adr/036-jvm-task-bundles-and-sdk.md), and the work is tracked in this repo's issues.

## Modules

- `brokoli-task` is the task API: the `@Task` annotation and the row types. It has no dependencies, because it sits on the classpath of every task and anything it pulled in would clash with the task's own dependencies.
- `brokoli-task-processor` is the annotation processor. At compile time it checks every `@Task` method and writes its task interface and parameters to `META-INF/brokoli/tasks/<class>.json`. It runs only in the compiler, so it never reaches a task's classpath.
- `brokoli-bundle` packages a compiled project's tasks into task-bundle/v2 archives, one per task, in the form core's `brokoli bundle jvm` writes.
- `brokoli-maven-plugin` runs it in a Maven build and attaches the bundles to the project.
- `brokoli-pipeline` is the authoring side: the pipeline builder, which compiles a pipeline to Brokoli IR and packages the tasks its `task` nodes run.

## Examples

The [`examples`](examples/README.md) module has runnable pipelines to start from: a database copy, an API source into a database, and a mapped source. Each one builds a pipeline, validates it, and prints its IR and digest.

```sh
./mvnw -B -pl examples -am -DskipTests compile
./mvnw -q -DskipTests install
./mvnw -q -pl examples exec:java -Dexec.mainClass=dev.brokoli.examples.databasecopy.DatabaseCopy
```

They are never published, so newcomers can clone the repo and run one without setting up a server. The [examples README](examples/README.md) lists them all and says how to add another.

## Writing a task

```java
public final class Scores {

    public record Reading(String sensor, double score) {
    }

    @Task(name = "Daily Rollup")
    public static List<Reading> dailyRollup(List<Reading> input, @Default("0.5") double threshold) {
        return input.stream().filter(reading -> reading.score() >= threshold).toList();
    }
}
```

Take and return `Rows` to leave the row schema undeclared, or a `List` of a record to declare it. A task can also return [a file or one value](#a-file-or-one-value). A binary column is a `byte[]` component in a record, and `getBytes` reads it from a `Row`; both need a server v0.34.0 or newer. A task that returns a `Duration`, in a row or as a value, needs a server v0.40.0 or newer: an older one fails it in every run. Every other parameter becomes a pipeline parameter, required unless it has `@Default`, and an annotation named `Nullable` (JSpecify's, for example) makes a value nullable. The method may declare any exception, such as `throws IOException`: when it throws one, the task fails with it as the error. Since JDK 23, javac runs no annotation processor it finds on the classpath, so name the processor in the build:

```xml
<plugin>
    <groupId>org.apache.maven.plugins</groupId>
    <artifactId>maven-compiler-plugin</artifactId>
    <configuration>
        <annotationProcessorPaths>
            <path>
                <groupId>dev.brokoli</groupId>
                <artifactId>brokoli-task-processor</artifactId>
                <version>${brokoli.version}</version>
            </path>
        </annotationProcessorPaths>
    </configuration>
</plugin>
```

Give the processor the same version as `brokoli-maven-plugin` and `brokoli-pipeline`, which read the file it writes.

The processor leaves `@Task`, `@Default` and `@Input` unclaimed, so other processors still see them, as Error Prone's [DoNotClaimAnnotations](https://errorprone.info/bugpattern/DoNotClaimAnnotations) rule asks. Under `-Xlint:all`, javac therefore warns `No processor claimed any of these annotations`, as it does for AutoValue. A build that also uses `-Werror` turns that one check off:

```xml
<compilerArgs>
    <arg>-Xlint:all</arg>
    <arg>-Xlint:-processing</arg>
    <arg>-Werror</arg>
</compilerArgs>
```

### A file or one value

A task that returns a `byte[]` makes a file, and `@MediaType` says of which kind. Any other type that a parameter can have, except a record, is one value:

```java
@Task
@MediaType("application/pdf")
public static byte[] invoice(List<Order> orders) {
    ...
}

@Task
public static double total(List<Order> orders) {
    return orders.stream().mapToDouble(Order::amount).sum();
}

@Task
public static Rows receipt(@Input Artifact invoice, @Input double total) {
    return Rows.of(Row.of(Map.of("type", invoice.mediaType(), "size", invoice.sizeBytes(), "total", total)));
}
```

The server stores the file with its media type, or with `application/octet-stream` when the task does not say one. Another task takes a file or a value as its `@Input`. A node that reads rows, such as a sink or a transform, does not: the server refuses such an edge when the pipeline is saved. A `String` is a value and not a file: return `text.getBytes(StandardCharsets.UTF_8)` for a text file.

A `Map<String, byte[]>` is several files, each with its name, and `@MediaType` then goes for each of them. Another task takes them as an `@Input Map<String, Artifact>`, by the same names:

```java
@Task
@MediaType("application/pdf")
public static Map<String, byte[]> invoices(List<Order> orders) {
    ...
}

@Task
public static long totalSize(@Input Map<String, Artifact> invoices) {
    return invoices.values().stream().mapToLong(Artifact::sizeBytes).sum();
}
```

With no files, the next task gets an empty `Map`. The server takes several files neither in an `@Input Artifact` nor in a task that runs once per item. `@MediaType` on a `Map` needs a server v0.40.1 or newer: an older one fails the task in every run.

A node that runs once per item gives its file or value once for each item. An input of one file or one value fails the run when it gets more than one. A `Map` gets the files of all items, and fails the run when two of them have the same name.

### Several inputs and outputs

A task with several outputs returns a record, and each component is an output with its name. A parameter with `@Input` is one more input:

```java
public record Order(long id, double amount) {
}

public record Parts(List<Order> orders, Rows refunds, @Nullable Rows rejected,
        @MediaType("text/csv") byte[] archive, long count) {
}

@Task
public static Parts split(Rows payments) {
    ...
}

@Task
public static Rows report(Rows paid, @Input Rows returned, @Input long count, @Input Artifact file,
        @Default("5") long limit) {
    ...
}
```

| | The output of a task | The `@Input` of the next one |
|---|---|---|
| Rows | `Rows` or a `List` of a record | `Rows` or a `List` of a record |
| A file | `byte[]`, its content, with `@MediaType` if you want to say what it is | `Artifact`, which says where the file is: `uri`, `mediaType`, `sizeBytes` and `checksum` |
| Several files | `Map<String, byte[]>`, the content of each by its name | `Map<String, Artifact>` |
| One value | any other type a parameter can have | the same type |

- The first parameter is always an input. It needs `@Input` only when it is not rows.
- In a task with several inputs, each has the name of its parameter.
- A `@Nullable` output may be left out by returning null for it: the next task then gets no rows or files, or null for a value or a file. A `@Nullable` input may have no edge and is then null.
- With JSpecify, a file that may be left out is a `byte @Nullable []`.
- A task that runs once per item, and a task in a group, has one input and one result.

Several inputs or outputs need a server v0.37.0 or newer. [Building a pipeline](#building-a-pipeline) shows how to connect them.

### A task that changes another system

The server may start a task again in the same run: when it fails and its node has retries, and when the worker that runs it dies. A task that only returns rows can take that. A task that makes a payment or sends a message says so with `effects`:

```java
@Task(effects = Effects.IDEMPOTENT_WITH_KEY)
public static Rows charge(Rows input) {
    String key = Effects.idempotencyKey();
    return input.map(order -> order.with("charge", bank.charge(order.getLong("cents"), key + "-" + order.getLong("id"))));
}
```

| `effects` | What the server does |
|---|---|
| `Effects.PURE`, the default | It may start the task again. |
| `Effects.IDEMPOTENT_WITH_KEY` | It may start the task again, and gives it a key that is the same each time in the run. A system that takes such a key makes the change once. |
| `Effects.NON_IDEMPOTENT` | It starts the task once in a run. If the task fails or its worker dies after that, the run fails. |

`Effects.idempotencyKey()` throws when there is no key, so no change is made without one. When a person resumes a run from this task, that is a new run: the task is started again, with a new key. All this needs a server v0.35.1 or newer; an older one may start every task again.

## Packaging tasks

`brokoli-maven-plugin` writes one task bundle per `@Task` method when the project is packaged:

```xml
<plugin>
    <groupId>dev.brokoli</groupId>
    <artifactId>brokoli-maven-plugin</artifactId>
    <version>${brokoli.version}</version>
    <executions>
        <execution>
            <goals>
                <goal>bundle</goal>
            </goals>
        </execution>
    </executions>
</plugin>
```

The plugin and `brokoli-task-processor` need the same version. A property such as `brokoli.version` sets it once for both. When you change it, run `mvn clean package`: without `clean`, Maven finds nothing to compile and keeps the task file of the old processor.

`mvn package` then writes `target/<finalName>-<method>.tar.gz` for each task and prints its digest, the `sha256:` a pipeline uses to reference it. Each bundle is attached with the method name as its classifier, so `mvn install` and `mvn deploy` publish it next to the jar. A bundle holds the project's classes and resources, and the jar of every `compile` and `runtime` dependency under `lib/`, `brokoli-task` included. The build fails on a bundle core would refuse on upload: more than 10000 entries, more than 64 MiB of files, or an archive over 64 MiB, with a message naming what takes the most. `-Dbrokoli.bundle.skip` skips the goal.

Every server that runs JVM tasks has Java 17 or newer. Classes compiled for a newer Java, such as 21, run only on that version or a later one, and their bundles say so in `requires`. A server v0.36.0 or newer with an older Java then fails the step before the task starts, and its error names both versions. To run on every server, compile with `<maven.compiler.release>17</maven.compiler.release>`. The classes of the dependencies do not count, so a dependency that needs a newer Java still fails when its class is loaded. Your own classes under `META-INF/versions` do not count either: Java reads that directory only in a jar, so a task never uses them.

## Building a pipeline

`brokoli-pipeline` has a method on `Pipeline` for each node type, named as in the Python and TypeScript SDKs, each taking a record of the node's options. `then` draws an edge and returns the node it points to:

```java
Pipeline p = Pipeline.builder("Sensor Readings")
        .project(TaskProject.of(Path.of("target/classes"), jars))
        .build();
DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/data/readings.json").format("json"));
NodeRef scaled = rows.then(p.task(Scores.class, "dailyRollup"));

String ir = p.toJson();
String digest = p.digest();
```

`task` adds a `task` node for a `@Task` method. The first call packages the project into one bundle per task, as the Maven plugin does, and the node references its task's bundle by digest. `p.taskBundles()` returns the bundles to upload before the pipeline. A node's id is made from its name, so `"Read"` is `read_1`. `p.render()` is the canonical rendering of core's `ir-canonicalization.md`, and `p.digest()` is its `sha256:`.

The server stops a task after 30 seconds. `TaskNode.options()` sets another timeout, with retries, a pool, limits for memory and CPU time, and a map:

```java
p.task(Scores.class, "dailyRollup", TaskNode.options()
        .timeout(Duration.ofMinutes(10))
        .retries(3)
        .maxMemoryMb(512), rows);
```

`maxMemoryMb` is the most the task's JVM may use for its heap. Without it the server's own limit applies, and if the server has none, the JVM chooses one from the memory of the machine. `maxCpuTime` is applied only by a server on Linux.

`output` names one output of a task that returns a record, and a task with several inputs takes a node for each, in the order of its parameters or by name:

```java
NodeRef parts = p.task(Payments.class, "split", payments);
parts.output("refunds").then(p.sinkDb("Refunds", SinkDb.options().connId("warehouse").table("refunds")));
p.task(Payments.class, "report", TaskNode.options()
        .input("count", parts.output("count"))
        .input("file", parts.output("archive")), parts.output("orders"), parts.output("refunds"));
```

An output of rows goes into any node that reads rows. One value and files go into the `@Input` of a task that takes them, and the server refuses them in a sink or a transform when the pipeline is saved. An input takes one node, and `union` makes one of several. The builder refuses a name the task does not have, and a task with no node for an input that is not `@Nullable`.

The builder takes the pipeline's schedule, overlap, SLA, dependencies, webhook and hooks, and the options of a node set its node key, retries, retry delay, timeout and pool, where the node takes them. Times are `java.time` values, written in the units the server reads: seconds for a timeout, milliseconds for a retry delay.

```java
Pipeline p = Pipeline.builder("Hourly Slices")
        .schedule("0 * * * *")
        .scheduleTimezone(ZoneId.of("Africa/Maputo"))
        .overlap(Overlap.WAIT)
        .sla(LocalTime.of(7, 30), ZoneId.of("Africa/Maputo"))
        .onFailure("https://hooks.example/oncall")
        .onNodeFailure("https://hooks.example/node")
        .build();
DatasetRef rows = p.sourceFile("Read", SourceFile.options()
        .path("/data/in.csv")
        .retries(3)
        .retryDelay(Duration.ofSeconds(2))
        .timeout(Duration.ofMinutes(1)));
p.bash("Refresh", rows, Bash.options().command("./refresh.sh").nodeKey("refresh"));
```

`overlap` says what a new run does while another run of the pipeline has not ended. With `Overlap.ALLOW`, the default, it starts as well. With `Overlap.WAIT` it starts when the runs before it have ended, and with `Overlap.SKIP` it does not run. Some runs are never skipped and wait instead, such as a retry or a slice of a backfill. `WAIT` and `SKIP` need a server v0.37.0 or newer: an older one refuses the pipeline.

A database source, a join, a quality check and a database sink:

```java
DatasetRef orders = p.sourceDb("Orders", SourceDb.options().connId("prod_pg").query("SELECT * FROM orders"));
DatasetRef users = p.sourceDb("Users", SourceDb.options().connId("prod_pg").query("SELECT id, email FROM users"));
DatasetRef joined = p.join("Enrich", orders, users, Join.options().on("user_id").type(JoinType.LEFT));
NodeRef gated = joined.then(p.qualityCheck("Gate", QualityCheck.options().rules(List.of(
        Map.of("rule", "not_null", "column", "email", "on_failure", "block")))));
gated.then(p.sinkDb("Load", SinkDb.options().connId("warehouse").table("orders_enriched").upsert("id")));
```

A join type, a collision policy and a write mode are enums, so a misspelled one is a compile error; core runs an unknown join type as an inner join. `rightAlias` sets the alias collision policy and `upsert` the upsert mode, each with the value it needs, so the combinations core refuses cannot be written.

An HTTP source, a script, an HTTP sink and a Slack message:

```java
DatasetRef items = p.sourceApi("Fetch", SourceApi.options()
        .url("https://api.example.com/items")
        .headers(Map.of("X-Api-Key", Interpolation.secret("items_key")))
        .records("data.items"));
NodeRef shaped = p.code("Shape", items, Code.python("output_data = {'columns': columns, 'rows': rows}"));
p.sinkApi("Push", shaped, SinkApi.options().url("/ingest").connId("sink_api").batchSize(250)
        .body(Map.of("source", "brokoli", "rows", "{{rows}}")));
p.notify("Alert", shaped, Notify.slack("https://hooks.slack.com/services/T0/B0/x").channel("#data-alerts"));
```

A script's language and a message's type are enums too, and each comes with the options it takes: only `Code.python` takes a Python interpreter, only `Code.typescript` a Node executable, and only `Notify.slack` a channel. A `sinkApi` sends each batch of rows as the body, or in the `body` given, in place of each value `"{{rows}}"`; the server refuses a body with no such value, and so does the builder.

A `sourceApi` can also read one value from the body, such as a count, or store the body as a file:

```java
NodeRef total = p.sourceApi("Total", SourceApi.scalar("meta.total").url("https://api.example.com/items"));
NodeRef logo = p.sourceApi("Logo", SourceApi.artifact().url("https://example.com/logo.png"));
```

A scalar gives one row with the column `value`; `SourceApi.scalar()` without a path takes the whole body. An artifact gives one row that says where the file is, in the columns `uri`, `media_type`, `size_bytes` and `checksum`. Neither takes a records path, a pagination, a schema or an execution profile, and only a scalar can run once per item.

A `sourceApi`, `sourceDb` or `sourceFile` declares the columns of the rows it reads with `schema`. A join of two nodes that declare one writes the schema of its output, as the Python SDK derives it:

```java
DatasetSchema users = DatasetSchema.of(
        Column.of("id", DataType.int64()),
        Column.of("name", DataType.string().nullable())).closed();
DatasetRef left = p.sourceApi("Users", SourceApi.options().url("/users").schema(users));
DatasetRef right = p.sourceDb("Orders", SourceDb.options().query("SELECT id, total FROM orders").schema(
        DatasetSchema.of(Column.of("id", DataType.int64()), Column.of("total", DataType.decimal(18, 2)))));
p.join("Enrich", left, right, Join.options().on("id"));
```

Each column type has its factory, such as `DataType.enumOf("new", "paid")`, `DataType.array(DataType.string())` or `DataType.record(RecordField.of("city", DataType.string()))`, and takes no null value unless `nullable()` says so. A union has none, because core refuses it in a dataset schema. `DataType.openRecord` is a record that may have fields it does not declare. `description` gives a type or a record field a text for people, such as `DataType.int64().description("The customer's number")`. When a source runs, the server checks the names of the columns it reads, and not the types of their values. A schema may have other columns unless `closed()` says it has none, and a join's schema is closed when both inputs' are. The join is refused while the pipeline is built when a key is not a column of its side's schema, when the keys' types differ and neither is `unknown`, or when its collision policy cannot name a right column.

A `union` appends the rows of two or more nodes' outputs. A `conditionNode` routes its input's rows down the branch `when` draws while its expression holds, and down the one `otherwise` draws when it does not:

```java
DatasetRef merged = p.union("Merge", a, b);
ConditionRef gate = p.conditionNode("Any Rows", merged, Condition.options().expression("row_count > 0"));
DatasetRef shaped = gate.when(p.transform("Shape", Transform.options().rules(rules)));
shaped.then(p.sinkFile("Load", SinkFile.options().path("/data/out.csv")));
gate.otherwise(p.notify("Nothing", Notify.webhook("https://hooks.example/x")));
```

`when` and `otherwise` return their target, so a branch is chained from its first node, as above; a target that already has an input is refused, because `gate.when(shaped.then(sink))` would route the branch to the sink. A condition takes exactly one input; for the first node of a group that is the item, and no edge leads to it. One that routes branches draws no edge with `then`, and another condition upstream or downstream of it is refused, as in the Python SDK. Its expression is checked only for being blank, and core refuses one outside its condition language when the pipeline is deployed.

A `wait` parks the run, holding no run slot, until its condition holds, and a `contractGate` enforces an actually-fine contract, given as its IR:

```java
DatasetRef orders = p.sourceFile("Read export", SourceFile.options().path("/data/exports/orders.csv"));
DatasetRef ready = p.wait("Upstream done", orders, Wait.pipeline("nightly")
        .pollInterval(Duration.ofMinutes(5))
        .timeout("4h"));
p.contractGate("Orders contract", ready, ContractGate.options().contract(contract));
```

Each condition has its factory, `Wait.fileExists`, `Wait.http`, `Wait.intervalElapsed` or `Wait.pipeline`, which takes what the server needs for it; only `Wait.http` takes an expected status. A wait's durations take a `Duration`, written as the Python SDK writes a number of seconds (`"300s"`, `"500ms"`), or a Go duration such as `"4h"`, written as given.

A `sourceApi` reads an endpoint page by page with a `pagination`, and `Interpolation` writes the values the server resolves when the node runs:

```java
DatasetRef items = p.sourceApi("Fetch", SourceApi.options()
        .url("https://api.example.com/items")
        .headers(Map.of("X-Api-Key", Interpolation.secret("items_key")))
        .params(Map.of("since", Interpolation.param("since")))
        .records("data.items")
        .pagination(Pagination.offset(100)
                .execution(PageExecution.options().maxConcurrency(4).pageMaxRetries(3))));
```

Each strategy has its factory, `Pagination.offset`, `cursor`, `numbered`, `nextLink` or `linkHeader`, which takes what the server needs for it, and a field of another strategy is refused. Its `execution` sets how many requests run at once, how many go out in a second, how often the node saves where it is and how a page is retried; the server reads it only while it pages.

A `profile` sets all of that at once, with the node's timeout and retries, to the values the Python and TypeScript SDKs have for the same name:

```java
DatasetRef items = p.sourceApi("Fetch", SourceApi.options()
        .url("https://api.example.com/items")
        .pagination(Pagination.offset(100))
        .profile(ExecutionProfile.publicApiSafe().requestsPerSecond(5)));
```

`ExecutionProfile.publicApiSafe()` keeps to 2 requests at once and 2 in a second, `highThroughput(20)` runs 8 at once at the rate you give, and `strict()` runs one at a time and fails the run when a setting would have no effect. A value set on the node or on the pagination's `execution` wins over the profile's. `strict()` needs a pagination, and only an `offset` or a `numbered` one can run more than one request at once with it. With the others it needs a server v0.34.2 or newer: an older one takes the pipeline, and then every run fails. No profile goes on a node that runs once per item.

`Interpolation.secret`, `param`, `variable` and `env` write `${secret.items_key}` and the like as a `String`, which goes in any text a node takes, whole or inside a larger value, so the IR holds the reference and never the value. In a query the server binds the value of a `${param.region}` or an `${item.id}`, so it goes there as the whole of a literal, `'${param.region}'`, or outside quotes for a number; one inside a longer literal, such as `'%${param.region}%'`, or in backticks is refused while the pipeline is built.

A `migrate` copies the rows a query returns from one database into a table of another, and a `dbt` runs a dbt command:

```java
p.migrate("Copy events", Migrate.options()
        .sourceConnId("oltp").targetConnId("dwh")
        .query("SELECT * FROM events").table("events")
        .upsert("id", "updated_at")
        .partition(MigratePartition.date("updated_at", "2026-01-01T00:00:00Z", "2026-02-01T00:00:00Z")
                .maxParallel(2)));
DatasetRef models = p.dbt("Models", Dbt.options()
        .command(DbtCommand.BUILD).select("marts").connId("dwh")
        .vars(Map.of("run_date", "2026-10-14")));
models.then(p.notify("Done", Notify.webhook("https://hooks.example.com/dbt")));
```

A partition splits the copy into ranges of one column that run in parallel, made with `MigratePartition.numeric` or `MigratePartition.date`; a date boundary is RFC 3339 text, written as given, or an `OffsetDateTime` or an `Instant`, written as the Python SDK writes a `datetime`. A partitioned copy must be an upsert whose key columns hold the partition column, into a table that already exists. A `dbt`'s `vars` given as a map are written as the Python SDK writes them, as compact JSON with sorted keys and only ASCII characters.

A `migrate` reads its whole query on every run, unless it copies only what changed:

```java
p.migrate("New orders", Migrate.options()
        .sourceConnId("crm").targetConnId("dwh")
        .query("SELECT * FROM orders").table("orders")
        .upsert("id")
        .cursorColumn("updated_at")
        .cursorNullPolicy(CursorNullPolicy.STOP));
p.migrate("Follow customers", Migrate.options()
        .sourceConnId("crm").targetConnId("dwh")
        .table("customers")
        .cdc("public.customers", "id")
        .deletePolicy(DeletePolicy.SOFT_DELETE));
```

`cursorColumn` reads the rows at or past the largest value the last run saw in that column, so the copy must be an upsert, and it does not see a row deleted at the source. `cdc` does: it copies a PostgreSQL table once and then follows its change log, and it takes the table and its key columns. `deletePolicy` keeps a row that left the source and marks it in `__brokoli_deleted_at`. `driftPolicy` says what happens to a column the source gained, for a copy with `createTable(true)`, and `routeRejects(true)` writes the rows the target refuses to a table of their own and goes on. A cursor column cannot go with a `cdc` or a delete policy, and a partition with none of the three. All of these need core v0.29.0: an older server ignores them and copies everything.

After a change of the source, the query, the cursor column or the target, a server v0.40.1 or newer copies everything once more, if the node has run on such a server before the change. Otherwise the run goes on from where the server was, so the earlier rows of the new source are never copied and the run still succeeds. After an upgrade, run the pipeline once before you change such a node. A `driftPolicy` in a `cdc` needs that version too: on an older server a new column makes every later run fail.

When several rows of an upsert have the same key columns, the server writes the last one. `dedupPolicy(DedupPolicy.FIRST)` on a `sinkDb` or `migrate` writes the first, and `DedupPolicy.FAIL` fails the run before anything is written. SQLite only knows `LATEST`, so another policy for an upsert into the URI of a SQLite database is refused while the pipeline is built. It needs core v0.34.2: an older server ignores it for most databases.

An upsert by a `sinkDb` or `migrate` into the URI of a ClickHouse database is refused while the pipeline is built, because ClickHouse has no upsert, and so is a `migrate` with a `cdc` or a delete policy, which both need one. The builder writes the URI of every other database, and the server refuses the ones it does not write to yet: as of v0.34.2, Snowflake, Databricks and Redshift, and BigQuery for an upsert. Before v0.34.2 it refuses Oracle too. It does so when the pipeline is saved, except for a `migrate` into Databricks, or into Oracle before v0.34.2, or an upsert by a `migrate` into BigQuery, which fails when the node runs. A connection is not checked, since only the server knows its database.

A `code`, `sourceDb`, `sourceApi` or `task` node can run once per item of a collection, the rows of another node's output, instead of once over its whole input:

```java
DatasetRef customers = p.sourceDb("Customers", SourceDb.options()
        .query("SELECT id, region FROM customers").connId("shop"));
DatasetRef orders = p.sourceDb("Orders", SourceDb.options()
        .query("SELECT * FROM orders WHERE customer_id = ${item.id}").connId("shop")
        .map(NodeMap.over(customers).key("id").maxParallel(8).onItemFailure(OnItemFailure.CONTINUE)));
```

Each item runs as its own instance, and a query or a request reads the item's columns as `${item.id}`; a request reads them only in the path or query of a full URL, a header or parameter value, or a value of a JSON body, where the server encodes them for their place. `NodeMap.zip("customer", customers).and("region", regions)` gives one item per position, that position's row of each collection. The node gets an edge from each collection, in the order they are given. What the server refuses for a mapped node is refused while the pipeline is built: an `${item...}` reference in a node that runs once or in any other place of a mapped request, a mapped `sourceApi` whose pagination checkpoints or paces its requests while more than one item runs at once, and a mapped `task` with no input port. A mapped `task` that outputs an artifact, or a collection of artifacts, gives one row per file, and the `map_key` column names the item each file came from; core runs it since v0.29.0. A `@Task` method cannot declare such an output yet, since it returns `Rows` or a `List` of a record (#118).

A `sinkFile`, `sinkDb` or `sinkApi` with a map writes the rows of the map's collection in parts. With `groupBy`, each distinct value of those columns is an item, which writes all of its rows; without it, each row is an item. This writes one file per region and day:

```java
DatasetRef exports = p.sourceFile("Exports", SourceFile.options()
        .path("inbound/orders_*.csv").connId("partner")
        .pick(FilePick.NEWEST).afterRead(AfterRead.moveTo("archive/")));
p.sinkFile("Per day", SinkFile.options()
        .path("orders/${item.region}/${item.day}.csv")
        .map(NodeMap.over(exports).groupBy("region", "day")));
```

A mapped `sinkFile` needs an item value in its path, and takes one nowhere else. A mapped `sinkDb` must be an upsert, cannot create or truncate the table, and takes no item value. A mapped `sinkApi` takes item values where a mapped `sourceApi` does. The input of a mapped sink has to be the node its map is over, because core writes only that node's rows. Core maps a sink since v0.29.0, and an older server refuses it when the pipeline is saved.

`pick(FilePick.NEWEST)` makes the file name in the path a pattern, and the run reads the file modified last among those that match. `afterRead(AfterRead.moveTo("archive/"))` moves the file once every node of the run has succeeded, so the next run does not read it again; it is refused in a group, where each item would move the file. Core reads both since v0.29.0. An older server does not read them: it looks for a file named as the pattern is, and leaves the file where it is.

A `group` runs several nodes once per item. The nodes its body adds belong to the group, and the group's output is made from every item's output, appended by default, or kept as one row per item with `Collect.LIST`:

```java
DatasetRef tables = p.sourceDb("Tables", SourceDb.options()
        .query("SELECT table_name FROM information_schema.tables").connId("warehouse"));
DatasetRef perTable = p.group("Per table", Group.options(NodeMap.over(tables).key("table_name")), g -> {
    NodeRef read = g.code("Read", Code.python("output_data = {'columns': columns, 'rows': rows}"));
    g.transform("Shape", read, Transform.options());
});
p.sinkDb("Write", perTable, SinkDb.options().table("all_tables").connId("warehouse"));
```

A node of the group has edges only to nodes of the same group, and the group's nodes start at one node, which reads each item, and end at one node, whose output is the item's. Inside a group only another group runs once per item. These are refused as the server refuses them, and a group that is refused, or whose body throws, leaves the pipeline as it was. A pipeline with a group is IR 2.3.

A `call` runs another pipeline of the same workspace as a step, and the next node starts when that run has succeeded:

```java
DatasetRef orders = p.call("Orders", Call.pipeline("load-orders")
        .params(Map.of("day", "${run.date}", "batch", 20261014)));
DatasetRef report = orders.then(p.call("Report", Call.pipeline("build-report")));
p.sinkFile("Runs", report, SinkFile.options()
        .path("/data/runs.sql").format("sql").table("runs").dialect("postgres").createTable(true));
```

The called pipeline has a run of its own and reads each parameter as text, as `${param.day}`. The node fails when that run fails, is cancelled or has not finished after 24 hours. Its output is one row with `child_run_id`, `pipeline_id` and `status`, and not the data of the called pipeline. An edge into a `call` only makes it wait for the node before it, and a `call` beside other nodes needs no edge; a server older than v0.32.0 refuses both. With `.retries(2)` the server runs the called pipeline again when its run fails, each time as a new run with 24 hours of its own. This needs a server v0.37.0 or newer: on an older one each retry fails at once, with the run that had failed before. In a `group` a `call` or a `wait` holds back only its own item. This needs core v0.33.0: on an older server the run fails when it goes on after the wait.

A pipeline can also depend on others as a whole. A gate holds it back, and a trigger starts it:

```java
Pipeline report = Pipeline.builder("Report")
        .dependsOn("customers")
        .dependsOn(
                Dependency.gate("rates").state(DependencyState.COMPLETED).within(Duration.ofHours(24)),
                Dependency.trigger("orders"))
        .params(Map.of("region", "emea"))
        .enabled(false)
        .build();
```

`dependsOn("customers")` is a gate too: a run of the report is blocked unless the last run of `customers` succeeded. A gate can ask for another end and limit how long ago it was. A trigger starts the report each time a run of `orders` succeeds, and does not hold back a run started in another way. Each pipeline can be given once, because the server uses only one dependency on it. The other pipelines have to be on the server first, and a server older than v0.32.0 finds them only by the id it gave them. `params` are the default values of `${param.region}`, which are text. A pipeline with `enabled(false)` does not run on its schedule, and a trigger starts it only with `whenPaused(true)`.

A `plugin` adds a node that a plugin on the server provides:

```java
DatasetRef orders = report.plugin("Orders", Plugin.source("source_acme", "orders")
        .config(Map.of("region", "${param.region}")));
report.plugin("Save", orders, Plugin.sink("sink_acme", "orders_copy"));
```

The type and the stream are the ones the plugin declares, and it has to be installed on the server before the deploy. `Plugin.transform(type)` makes new rows from the ones of its input, and has no stream. It needs core v0.33.0: an older server runs only the sources and sinks of a plugin and refuses it. `Plugin.action(type)` does something, such as starting a job in another system, with or without an input, so a pipeline can start with one. It needs core v0.34.2, and so do the saved connections a plugin gets from its settings: `config(Map.of("conn_id", "acme"))` names one, and a list in `connections` names several.

An `applyPipelines` creates, updates and retires pipelines to match the rows it is given, for one pipeline per customer, table or site:

```java
DatasetRef shops = p.sourceDb("Shops", SourceDb.options()
        .query("SELECT id, definition FROM shop_pipelines").connId("crm"));
NodeRef definitions = p.code("Define", shops, Code.python(
        "output_data = {'columns': ['key', 'pipeline'],"
                + " 'rows': [{'key': r['id'], 'pipeline': r['definition']} for r in rows]}"));
p.applyPipelines("Apply", definitions, ApplyPipelines.options().apply(ApplyMode.AUTO).maxPipelines(200));
```

Each row has a `key`, which names the pipeline from one run to the next, and its definition in `pipeline`, as `toJson()` returns it. A pipeline whose key is no longer there is paused and kept. With `ApplyMode.REVIEW`, the default, a new pipeline is created paused and a later change waits as a change request. `runOnInputChange(true)` also runs the pipeline each time another one writes a file or table it reads. A run acts with the permissions of the person who last saved the pipeline. A pipeline can have one `applyPipelines`, outside every group and with one input, and any other is refused while the pipeline is built. Core has it since v0.30.0, and its [generators guide](https://github.com/Tnsor-Labs/brokoli/blob/main/docs/generators.md) has the rules.

An edge the server refuses is refused on the line that draws it: one out of a sink, a `notify` or a `migrate`, and one into a source, a `dbt` or a `migrate`, which read no other node's output, unless the node runs once per item of the node the edge comes from. So a `migrate` stands alone, and a `wait` goes after the node that reads, as in the example above, not before it. An edge that would close a cycle is refused too.

`p.validate()` lists what the server would refuse that depends on the whole pipeline, so no single call can refuse it: a pipeline with no node, with a `contractGate` or a `conditionNode` that has no input, with no node to start with, or with more than one node where a node has no edge. A `migrate`, a `call`, a `bash`, a `dbt` and an action of a plugin need none; a server older than v0.37.0 refuses such a `bash`, `dbt` or action. A pipeline can start with a node that reads data without an input, such as a source, a `dbt` or a `migrate`, with a `call` that no edge leads to, or with such a `code`, `bash` or `wait`, which a server older than v0.32.0 refuses. It cannot start with a `task`, because a `@Task` method takes an input, unless the method has several and each of them is `@Nullable`. In a pipeline of IR 2.1 or later, such as one with a branch or a group, it also lists a `conditionNode` with a blank expression and an edge drawn from one with `then`. It returns an empty list when there is none, and the IR can be written either way.

So far the builder has `sourceFile`, `sourceApi`, `sourceDb`, `migrate`, `dbt`, `transform`, `join`, `union`, `conditionNode`, `wait`, `contractGate`, `qualityCheck`, `code`, `notify`, `sinkFile`, `sinkApi`, `sinkDb`, `bash`, `task`, `group`, `call`, `plugin` and `applyPipelines`. The other node types come next, one group at a time, each checked against the Python SDK's output in `python-reference/`.

## How it fits with the rest of Brokoli

- **Java 17 is the floor**, the same minimum core's JVM harness requires (`pkg/taskharness/jvmharness/invocation.go`). CI builds on 17, 21 and 25.
- **The IR matches the Python SDK byte for byte.** For the same pipeline, the IR and its `sha256:` digest must be identical to what [brokoli-sdk](https://github.com/Tnsor-Labs/brokoli-sdk) emits, following core's `docs/schema/ir-canonicalization.md`. [brokoli-typescript](https://github.com/Tnsor-Labs/brokoli-typescript) enforces the same rule with differential fixtures. Schemas are copied from core's `docs/schema/` and checked against it, never edited here.
- **Tasks run in core's JVM harness.** `Harness.java` calls a `public static` method that takes no arguments or a single `java.util.Map`, with staged input rows under the `"input"` key. The SDK builds on that contract.

## Building

```sh
./mvnw verify
```

On Windows use `mvnw.cmd`. The end-to-end test, which runs a bundle on a core server, needs one running; [CONTRIBUTING.md](CONTRIBUTING.md) says how to run it. Contributions follow CONTRIBUTING.md.

## Security scanning

The project runs a security scanning pipeline in GitHub Actions, separate from the build/test `verify` job:

- **CodeQL** (`.github/workflows/codeql.yml`): static analysis for Java on every pull request and on a weekly schedule (Mondays 08:00 UTC). Results appear in the repository Security tab.
- **Dependency Review** (`.github/workflows/dependency-review.yml`): runs on every pull request and flags/blocks a PR that introduces a known-vulnerable or badly licensed dependency before merge.
- **Dependency vulnerability scan** (`.github/workflows/dependency-scan.yml`): OWASP Dependency-Check scan of the compile and runtime dependencies of the published modules (`brokoli-task`, `brokoli-task-processor`, `brokoli-bundle`, `brokoli-maven-plugin` and `brokoli-pipeline`) on pushes to `main` and `develop`, weekly, and on demand. Fails on findings with CVSS >= 7 (`--failOnCVSS 7`). Results are uploaded as a SARIF file to the Security tab.

### Suppressing a reviewed false positive

If Dependency-Check reports a false positive, review it and add a `<suppress>` entry to `.github/dependency-check-suppressions.xml` (matching the finding by CVE or package URL), with a note explaining why it is a false positive and who approved it. The suppression file is referenced from `dependency-scan.yml` via `--suppression`.

## Code of conduct

Participation in this project is governed by the [Code of Conduct](CODE_OF_CONDUCT.md).
Report concerns to the maintainers at brokoli@orkestri.site.

## Security

To report a vulnerability, please follow our [security policy](SECURITY.md). Do
not open a public issue for security problems.

## License

Apache License 2.0, see [LICENSE](LICENSE).
