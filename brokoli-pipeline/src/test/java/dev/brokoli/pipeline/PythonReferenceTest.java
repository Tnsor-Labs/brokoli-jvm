package dev.brokoli.pipeline;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class PythonReferenceTest {

    private static final Path REFERENCE = Path.of(System.getProperty("brokoli.python-reference", "../python-reference"));
    private static final Path EXPECTED = REFERENCE.resolve("expected");
    private static final Path LOCAL_EXPECTED = REFERENCE.resolve("local").resolve("expected");
    private static final ZoneId MAPUTO = ZoneId.of("Africa/Maputo");

    static Stream<Arguments> fixtures() {
        return Stream.of(
                Arguments.of("minimal", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::minimal),
                Arguments.of("options", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::options),
                Arguments.of("bash", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::bash),
                Arguments.of("data", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::data),
                Arguments.of("join_collision_alias", EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::joinCollisionAlias),
                Arguments.of("io_options", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::ioOptions),
                Arguments.of("branch", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::branch),
                Arguments.of("dataset_schema", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::datasetSchema),
                Arguments.of("dataset_schema_join", EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::datasetSchemaJoin),
                Arguments.of("api", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::api),
                Arguments.of("node_map", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::nodeMap),
                Arguments.of("group", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::group),
                Arguments.of("files_and_sinks", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::filesAndSinks),
                Arguments.of("apply_pipelines", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::applyPipelines),
                Arguments.of("migrate_changes", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::migrateChanges),
                Arguments.of("call", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::call),
                Arguments.of("dependencies", EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::dependencies),
                Arguments.of("sla_utc", LOCAL_EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::slaUtc),
                Arguments.of("retry_delay_only", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::retryDelayOnly),
                Arguments.of("node_key_between_ids", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::nodeKeyBetweenIds),
                Arguments.of("api_code_notify_options", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::apiCodeNotifyOptions),
                Arguments.of("wait_contract_source_first", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::waitContractSourceFirst),
                Arguments.of("migrate_dbt_options_standalone", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::migrateDbtOptionsStandalone),
                Arguments.of("sink_api_body", LOCAL_EXPECTED, (Supplier<Pipeline>) PythonReferenceTest::sinkApiBody),
                Arguments.of("apply_pipelines_defaults", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::applyPipelinesDefaults),
                Arguments.of("group_branches_meet", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::groupBranchesMeet),
                Arguments.of("group_starts_with_condition", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::groupStartsWithCondition),
                Arguments.of("dedup_parts_and_actions", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::dedupPartsAndActions),
                Arguments.of("migrate_changes_defaults", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::migrateChangesDefaults),
                Arguments.of("call_defaults", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::callDefaults),
                Arguments.of("steps_that_stand_alone", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::stepsThatStandAlone),
                Arguments.of("dependencies_defaults", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::dependenciesDefaults),
                Arguments.of("source_api_profiles", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::sourceApiProfiles),
                Arguments.of("dataset_schema_descriptions", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::datasetSchemaDescriptions),
                Arguments.of("source_api_responses", LOCAL_EXPECTED,
                        (Supplier<Pipeline>) PythonReferenceTest::sourceApiResponses));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    void rendersThePipelineByteForByteAsThePythonSdkDoes(String fixture, Path expected, Supplier<Pipeline> pipeline)
            throws IOException {
        assertThat(pipeline.get().render()).isEqualTo(read(expected, fixture + ".ir.json"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    void digestsThePipelineAsThePythonSdkDoes(String fixture, Path expected, Supplier<Pipeline> pipeline)
            throws IOException {
        assertThat(pipeline.get().digest()).isEqualTo(read(expected, fixture + ".digest").strip());
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    void compilesIrThatCoresSchemaAccepts(String fixture, Path expected, Supplier<Pipeline> pipeline) {
        assertThat(CoreSchema.pipelineErrors(pipeline.get().toJson())).isEmpty();
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("fixtures")
    void findsNoProblemTheServerWouldRefuse(String fixture, Path expected, Supplier<Pipeline> pipeline) {
        assertThat(pipeline.get().validate()).isEmpty();
    }

    private static Pipeline minimal() {
        Pipeline p = Pipeline.builder("Sales ETL")
                .pipelineId("sales-etl")
                .description("Clean the daily sales file")
                .tags("finance", "daily")
                .build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/data/sales.csv").format("csv"));
        DatasetRef clean = rows.then(p.transform("Clean", Transform.options().rules(List.of(
                Map.of("type", "rename", "mapping", Map.of("amt", "amount")),
                Map.of("type", "filter", "condition", "amount > 0")))));
        clean.then(p.sinkFile("Write", SinkFile.options().path("/data/out.csv").format("csv")));
        return p;
    }

    private static Pipeline options() {
        Pipeline p = Pipeline.builder("Hourly Slices")
                .pipelineId("hourly-slices")
                .schedule("0 * * * *")
                .scheduleTimezone(MAPUTO)
                .catchUp(true)
                .overlap(Overlap.WAIT)
                .sla(LocalTime.of(7, 30), MAPUTO)
                .dependsOn("upstream-etl")
                .tags("intervals")
                .webhook(true)
                .onFailure("https://hooks.example/oncall")
                .build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/data/in.csv").format("csv"));
        rows.then(p.sinkFile("Slice", SinkFile.options().path("/data/slice-${interval.start}.csv").format("csv")));
        return p;
    }

    private static Pipeline bash() {
        Pipeline p = Pipeline.builder("Bash export").pipelineId("bash-export").build();
        DatasetRef source = p.sourceFile("Input", SourceFile.options().path("/data/in.csv"));
        p.bash("Refresh", source, Bash.options()
                .command("./refresh.sh --since \"$SINCE\"")
                .workingDir("/data/jobs")
                .env(Map.of("SINCE", "${param.since}"))
                .timeout(Duration.ofSeconds(600))
                .retries(2)
                .retryDelay(Duration.ofSeconds(30))
                .maxMemoryMb(512)
                .maxCpuTime(Duration.ofSeconds(300))
                .nodeKey("refresh-export"));
        return p;
    }

    private static Pipeline data() {
        Pipeline p = Pipeline.builder("Warehouse Load").pipelineId("warehouse-load").build();
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options().connId("prod_pg").query("SELECT * FROM orders"));
        DatasetRef users = p.sourceDb("Users", SourceDb.options()
                .connId("prod_pg")
                .query("SELECT id, email FROM users"));
        DatasetRef joined = p.join("Enrich", orders, users, Join.options().on("user_id"));
        NodeRef gated = joined.then(p.qualityCheck("Gate", QualityCheck.options().rules(List.of(
                Map.of("rule", "not_null", "column", "email", "on_failure", "block")))));
        gated.then(p.sinkDb("Load", SinkDb.options().connId("warehouse").table("orders_enriched").upsert("id")));
        return p;
    }

    private static Pipeline joinCollisionAlias() {
        Pipeline p = Pipeline.builder("Join Collision Policy").pipelineId("join-collision-policy").build();
        DatasetRef left = p.sourceDb("Left", SourceDb.options()
                .connId("warehouse")
                .query("SELECT id, name FROM left_table"));
        DatasetRef right = p.sourceDb("Right", SourceDb.options()
                .connId("warehouse")
                .query("SELECT id, name FROM right_table"));
        p.join("Merge", left, right, Join.options().on("id").rightAlias("right_row"));
        return p;
    }

    private static Pipeline ioOptions() {
        Pipeline p = Pipeline.builder("IO options").pipelineId("io-options").build();
        DatasetRef file = p.sourceFile("Read file", SourceFile.options()
                .path("/data/in.csv")
                .retries(3)
                .timeout(Duration.ofSeconds(60))
                .pool("files"));
        DatasetRef api = p.sourceApi("Fetch", SourceApi.options()
                .url("https://api.example.com/graphql")
                .sourceType("graphql")
                .pool("api"));
        DatasetRef db = p.sourceDb("Query", SourceDb.options().query("SELECT 1").connId("warehouse").pool("warehouse"));
        NodeRef shaped = p.code("Shape", file, Code.typescript("export default (rows) => rows")
                .nodePath("/usr/bin/node")
                .maxMemoryMb(256)
                .maxCpuTime(Duration.ofSeconds(30))
                .retries(1)
                .retryDelay(Duration.ofMillis(2000))
                .pool("compute"));
        p.sinkDb("Load", shaped, SinkDb.options()
                .table("events")
                .connId("clickhouse")
                .createTable(true)
                .tableEngine("ReplacingMergeTree")
                .retries(2)
                .timeout(Duration.ofSeconds(300))
                .pool("clickhouse"));
        p.sinkFile("Save", api, SinkFile.options().path("/data/out.csv").pool("files"));
        p.sinkApi("Post", db, SinkApi.options().url("https://hooks.example.com/x").retries(1).pool("api"));
        p.notify("Tell", db, Notify.webhook("https://hooks.example.com/notify")
                .retries(2)
                .retryDelay(Duration.ofMillis(1000)));
        return p;
    }

    private static Pipeline branch() {
        Pipeline p = Pipeline.builder("Guarded Load").pipelineId("guarded-load").build();
        DatasetRef a = p.sourceFile("Read A", SourceFile.options().path("/data/a.csv").format("csv"));
        DatasetRef b = p.sourceFile("Read B", SourceFile.options().path("/data/b.csv").format("csv"));
        DatasetRef merged = p.union("Merge", a, b);
        ConditionRef gate = p.conditionNode("Any Rows", merged, Condition.options().expression("row_count > 0"));
        DatasetRef shaped = gate.when(p.transform("Shape", Transform.options().rules(List.of(
                Map.of("type", "rename", "mapping", Map.of("x", "y"))))));
        shaped.then(p.sinkFile("Load", SinkFile.options().path("/data/out.csv").format("csv")));
        gate.otherwise(p.notify("Nothing", Notify.webhook("https://hooks.example/x")));
        return p;
    }

    private static Pipeline datasetSchema() {
        Pipeline p = Pipeline.builder("Dataset Schema").pipelineId("dataset-schema").build();
        p.sourceApi("Fetch", SourceApi.options()
                .url("https://example.test/data")
                .schema(DatasetSchema.of(Column.of("id", DataType.int64()),
                        Column.of("name", DataType.string().nullable())).closed()));
        return p;
    }

    private static Pipeline datasetSchemaJoin() {
        Pipeline p = Pipeline.builder("Dataset Schema Join").pipelineId("dataset-schema-join").build();
        DatasetSchema rows = DatasetSchema.of(Column.of("id", DataType.int64()), Column.of("name", DataType.string()))
                .closed();
        DatasetRef left = p.sourceApi("Left", SourceApi.options().url("https://example.test/left").schema(rows));
        DatasetRef right = p.sourceApi("Right", SourceApi.options().url("https://example.test/right").schema(rows));
        p.join("Merge", left, right, Join.options().on("id").rightAlias("right_row"));
        return p;
    }

    private static Pipeline datasetSchemaDescriptions() {
        Pipeline p = Pipeline.builder("Described Columns").pipelineId("described-columns").build();
        DataType address = DataType.openRecord(
                RecordField.of("city", DataType.string().description("Its name")).description("Where the customer is"),
                RecordField.of("geo", DataType.record(RecordField.of("lat", DataType.float64()))).optional())
                .nullable().description("As the customer wrote it");
        DatasetRef customers = p.sourceFile("Customers", SourceFile.options().path("/data/customers.json")
                .format("json")
                .schema(DatasetSchema.of(Column.of("id", DataType.int64().description("The customer's number")),
                        Column.of("address", address),
                        Column.of("labels", DataType.map(DataType.array(DataType.string().description("One label")))),
                        Column.of("total", DataType.decimal(18, 2).description(""))).closed()));
        DatasetRef visits = p.sourceDb("Visits", SourceDb.options().query("SELECT id, address FROM visits")
                .connId("crm")
                .schema(DatasetSchema.of(Column.of("id", DataType.int64()),
                        Column.of("address", DataType.openRecord().description("Of the shop, \u00e0 la carte")))));
        p.join("Merge", customers, visits, Join.options().on("id"));
        return p;
    }

    private static Pipeline waitContractSourceFirst() {
        Pipeline p = Pipeline.builder("Wait and contract").pipelineId("wait-contract").build();
        DatasetRef source = p.sourceFile("Read export", SourceFile.options().path("/data/exports/orders.csv"));
        DatasetRef ready = p.wait("Export landed", source, Wait.fileExists("/data/exports/*.csv")
                .pollInterval(Duration.ofSeconds(300))
                .timeout("4h")
                .offset(Duration.ofMillis(500))
                .nodeKey("export-landed"));
        DatasetRef passed = p.wait("Upstream done", ready, Wait.pipeline("nightly"));
        p.contractGate("Orders contract", passed, ContractGate.options().contract(Map.of(
                "ir_version", "1.0",
                "contract", Map.of("id", "orders", "version", "1"),
                "input", Map.of("kind", "record-stream"),
                "rules", List.of(Map.of(
                        "id", "email-valid",
                        "kind", "record",
                        "path", "$.email",
                        "predicate", Map.of("op", "format", "format", "email"),
                        "on_breach", Map.of("severity", "error", "action", "quarantine")))))
                .retries(1));
        return p;
    }

    private static Pipeline api() {
        Pipeline p = Pipeline.builder("Item Sync").pipelineId("item-sync").build();
        DatasetRef items = p.sourceApi("Fetch", SourceApi.options()
                .url("https://api.example.com/items")
                .headers(Map.of("X-Api-Key", Interpolation.secret("items_key")))
                .params(Map.of("since", Interpolation.param("since"), "status", "active"))
                .records("data.items")
                .timeout(Duration.ofSeconds(30))
                .retries(3)
                .pagination(Pagination.offset(100).execution(PageExecution.options().pageMaxRetries(3))));
        items.then(p.sinkApi("Push", SinkApi.options().url("https://sink.example.com/ingest").method("POST")));
        return p;
    }

    private static Pipeline nodeMap() {
        Pipeline p = Pipeline.builder("Node map").pipelineId("node-map").build();
        DatasetRef customers = p.sourceDb("Customers", SourceDb.options()
                .query("SELECT id, region FROM customers")
                .connId("shop"));
        DatasetRef regions = p.sourceDb("Regions", SourceDb.options()
                .query("SELECT region FROM regions")
                .connId("shop"));
        p.sourceDb("Orders", SourceDb.options()
                .query("SELECT * FROM orders WHERE customer_id = ${item.id}")
                .connId("shop")
                .map(NodeMap.over(customers).key("id").maxItems(500).maxParallel(8)
                        .onItemFailure(OnItemFailure.CONTINUE)));
        p.sourceApi("Profile", SourceApi.options()
                .url("https://api.example.com/customers/${item.id}")
                .map(NodeMap.over(customers)));
        p.code("Pair", customers, Code.python("output_data = {'columns': columns, 'rows': rows}")
                .map(NodeMap.zip("customer", customers).and("region", regions).onItemFailure(OnItemFailure.SKIP)));
        return p;
    }

    private static Pipeline group() {
        Pipeline p = Pipeline.builder("Mapped groups").pipelineId("mapped-groups").build();
        DatasetRef tables = p.sourceDb("Tables", SourceDb.options()
                .query("SELECT table_name FROM information_schema.tables")
                .connId("warehouse"));
        DatasetRef perTable = p.group("Per table", Group.options(NodeMap.over(tables).key("table_name")
                .onItemFailure(OnItemFailure.CONTINUE)).collect(Collect.UNION), g -> {
                    NodeRef read = g.code("Read",
                            Code.python("output_data = {'columns': ['table_name'], 'rows': rows}"));
                    g.transform("Shape", read, Transform.options().rules(List.of(
                            Map.of("type", "rename", "mapping", Map.of("a", "b")))));
                });
        p.sinkDb("Sink one", perTable, SinkDb.options().table("all_tables").connId("warehouse"));
        DatasetRef parts = p.sourceDb("Parts", SourceDb.options().query("SELECT part FROM parts").connId("warehouse"));
        DatasetRef perPart = p.group("Per partition", Group.options(NodeMap.over(parts).key("part"))
                .collect(Collect.LIST), g -> g.code("Load",
                        Code.python("output_data = {'columns': ['part'], 'rows': rows}")));
        p.sinkDb("Sink two", perPart, SinkDb.options().table("all_parts").connId("warehouse"));
        return p;
    }

    private static Pipeline filesAndSinks() {
        Pipeline p = Pipeline.builder("Files and sinks").pipelineId("files-and-sinks").build();
        DatasetRef orders = p.sourceFile("Orders", SourceFile.options()
                .path("inbound/orders_*.csv")
                .connId("partner")
                .pick(FilePick.NEWEST)
                .afterRead(AfterRead.moveTo("archive/")));
        p.sinkFile("Per day", orders, SinkFile.options()
                .path("orders/${item.region}/${item.day}.csv")
                .map(NodeMap.over(orders).groupBy("region", "day").maxParallel(8)));
        p.sinkApi("Per region", orders, SinkApi.options()
                .url("https://api.example.com/${item.region}")
                .map(NodeMap.over(orders).groupBy("region")));
        p.sinkDb("Upsert", orders, SinkDb.options()
                .table("orders")
                .connId("db")
                .upsert("id")
                .map(NodeMap.over(orders).key("id")));
        return p;
    }

    private static Pipeline applyPipelines() {
        Pipeline p = Pipeline.builder("Shop loads").pipelineId("shops").build();
        DatasetRef rows = p.sourceFile("Definitions", SourceFile.options()
                .path("/data/pipelines.json")
                .format("json"));
        p.applyPipelines("Apply", rows, ApplyPipelines.options()
                .apply(ApplyMode.AUTO)
                .maxPipelines(200)
                .maxNodes(20)
                .allowEmpty(false)
                .runOnInputChange(true));
        return p;
    }

    private static Pipeline groupBranchesMeet() {
        Code sameRows = Code.python("output_data = rows");
        Pipeline p = Pipeline.builder("Order checks").pipelineId("order-checks").build();
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options()
                .query("SELECT shop, total FROM orders")
                .connId("shop"));
        p.group("Per shop", Group.options(NodeMap.over(orders).key("shop")), g -> {
            ConditionRef big = g.conditionNode("Big", g.code("First", sameRows),
                    Condition.options().expression("row_count > 0"));
            NodeRef left = big.when(g.code("Left", sameRows));
            NodeRef right = big.otherwise(g.code("Right", sameRows));
            DatasetRef check = g.contractGate("Check", ContractGate.options().contract(Map.of(
                    "ir_version", "1.0",
                    "contract", Map.of("id", "orders", "version", "1"),
                    "input", Map.of("kind", "record-stream"),
                    "rules", List.of(Map.of(
                            "id", "unique-shop",
                            "kind", "stream",
                            "path", "$.shop",
                            "predicate", Map.of("op", "unique"),
                            "on_breach", Map.of("action", "reject"))))));
            left.then(check);
            right.then(check);
        });
        return p;
    }

    private static Pipeline groupStartsWithCondition() {
        Code sameRows = Code.python("output_data = rows");
        Pipeline p = Pipeline.builder("Order checks").pipelineId("order-checks").build();
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options()
                .query("SELECT shop, total FROM orders")
                .connId("shop"));
        p.group("Per shop", Group.options(NodeMap.over(orders).key("shop")), g -> {
            ConditionRef big = g.conditionNode("Big", Condition.options().expression("row_count > 0"));
            g.union("Both", big.when(g.code("Left", sameRows)), big.otherwise(g.code("Right", sameRows)));
        });
        return p;
    }

    private static Pipeline applyPipelinesDefaults() {
        Pipeline p = Pipeline.builder("Table loads").pipelineId("table-loads").build();
        DatasetRef definitions = p.sourceDb("Definitions", SourceDb.options()
                .query("SELECT key, pipeline FROM table_loads")
                .connId("catalog"));
        p.applyPipelines("Apply", definitions, ApplyPipelines.options());
        return p;
    }

    private static Pipeline apiCodeNotifyOptions() {
        Pipeline p = Pipeline.builder("Item Push").pipelineId("item-push").build();
        DatasetRef items = p.sourceApi("Search", SourceApi.options()
                .url("/items/search")
                .method("POST")
                .headers(Map.of("Accept", "application/json", "X-Api-Key", "${secret.items_key}"))
                .body(Map.of("query", "{ items { id } }", "limit", 100,
                        "nested", Map.of("active", true, "tags", Arrays.asList("a", null))))
                .connId("items_api")
                .params(Map.of("since", "${param.since}", "status", "active"))
                .records("data.items")
                .retries(2)
                .retryDelay(Duration.ofMillis(1500))
                .timeout(Duration.ofSeconds(45)));
        NodeRef shaped = p.code("Shape", items, Code.python("output_data = {'columns': columns, 'rows': rows}")
                .pythonPath("/opt/venv/bin/python")
                .timeout(Duration.ofSeconds(120))
                .maxMemoryMb(512)
                .maxCpuTime(Duration.ofSeconds(60)));
        p.sinkApi("Push", shaped, SinkApi.options()
                .url("https://sink.example.com/ingest")
                .method("PUT")
                .headers(Map.of("X-Source", "brokoli"))
                .connId("sink_api")
                .batchSize(250)
                .basicAuth("loader", "${secret.sink_password}")
                .timeout(Duration.ofSeconds(30))
                .pool("api"));
        p.notify("Alert", shaped, Notify.slack("https://hooks.slack.com/services/T0/B0/x")
                .message("Pipeline {{pipeline}} pushed {{rows}} rows")
                .channel("#data-alerts")
                .timeout(Duration.ofSeconds(10)));
        return p;
    }

    private static Pipeline slaUtc() {
        Pipeline p = Pipeline.builder("Morning Report")
                .pipelineId("morning-report")
                .schedule("0 6 * * *")
                .scheduleTimezone(ZoneOffset.UTC)
                .sla(LocalTime.of(6, 5))
                .build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/data/in.csv").format("csv"));
        rows.then(p.sinkFile("Write", SinkFile.options().path("/data/out.csv").format("csv")));
        return p;
    }

    private static Pipeline retryDelayOnly() {
        Pipeline p = Pipeline.builder("Slow Upstream").pipelineId("slow-upstream").build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options()
                .path("/data/in.csv")
                .format("csv")
                .retryDelay(Duration.ofMillis(1500)));
        rows.then(p.sinkFile("Write", SinkFile.options()
                .path("/data/out.csv")
                .format("csv")
                .timeout(Duration.ofSeconds(30))));
        return p;
    }

    private static Pipeline nodeKeyBetweenIds() {
        Pipeline p = Pipeline.builder("Three Reads").pipelineId("three-reads").build();
        DatasetRef first = p.sourceFile("Read", SourceFile.options().path("/data/a.csv").format("csv"));
        DatasetRef keyed = p.sourceFile("Read", SourceFile.options()
                .path("/data/b.csv")
                .format("csv")
                .nodeKey("read_2"));
        DatasetRef last = p.sourceFile("Read", SourceFile.options().path("/data/c.csv").format("csv"));
        first.then(p.sinkFile("Write", SinkFile.options().path("/data/a-out.csv").format("csv")));
        keyed.then(p.sinkFile("Write", SinkFile.options().path("/data/b-out.csv").format("csv")));
        last.then(p.sinkFile("Write", SinkFile.options().path("/data/c-out.csv").format("csv")));
        return p;
    }

    private static Pipeline migrateChanges() {
        Pipeline p = Pipeline.builder("Copy changes").pipelineId("copy-changes").build();
        Migrate crm = Migrate.options().sourceConnId("crm").targetConnId("dwh");
        p.migrate("New orders", crm.query("SELECT * FROM orders").table("orders")
                .upsert("id")
                .createTable(true)
                .cursorColumn("updated_at")
                .cursorNullPolicy(CursorNullPolicy.STOP)
                .driftPolicy(DriftPolicy.FAIL)
                .dedupPolicy(DedupPolicy.LATEST)
                .routeRejects(true));
        p.migrate("Follow customers", crm.table("customers")
                .cdc("public.customers", "id")
                .cdcMaxBatch(500)
                .deletePolicy(DeletePolicy.SOFT_DELETE));
        return p;
    }

    private static Pipeline dedupPartsAndActions() {
        Pipeline p = Pipeline.builder("Nightly").pipelineId("nightly").build();
        Plugin refresh = Plugin.action("acme_refresh");
        DatasetRef started = p.plugin("Refresh", refresh.config(Map.of("connections", List.of("acme", "lake"))));
        DatasetRef orders = p.plugin("Refresh orders", started, refresh.config(Map.of("conn_id", "acme")));
        p.sinkDb("Load", orders, SinkDb.options()
                .connId("dwh")
                .table("orders")
                .upsert("id")
                .createTable(true)
                .dedupPolicy(DedupPolicy.FIRST)
                .pool("dwh"));
        p.sinkFile("Archive", orders, SinkFile.options()
                .path("archive/orders.csv")
                .connId("exports-s3")
                .partSizeMb(64)
                .retries(1));
        p.migrate("Copy customers", Migrate.options()
                .sourceConnId("crm")
                .targetConnId("dwh")
                .query("SELECT * FROM customers")
                .table("customers")
                .upsert("id")
                .dedupPolicy(DedupPolicy.FAIL));
        return p;
    }

    private static Pipeline migrateChangesDefaults() {
        Pipeline p = Pipeline.builder("Copy changes").pipelineId("copy-changes").build();
        Migrate crm = Migrate.options().sourceConnId("crm").targetConnId("dwh");
        p.migrate("New orders", crm.query("SELECT * FROM orders").table("orders").upsert("id")
                .cursorColumn("updated_at"));
        p.migrate("Follow customers", crm.table("customers").cdc("public.customers", "id"));
        p.migrate("Follow some", crm.query("SELECT id, total FROM public.orders").table("totals")
                .upsert("id")
                .cdc("public.orders", "id", "line")
                .routeRejects(false));
        p.migrate("Mark gone", crm.query("SELECT * FROM shops").table("shops").upsert("id")
                .createTable(true)
                .driftPolicy(DriftPolicy.ADD)
                .deletePolicy(DeletePolicy.SOFT_DELETE));
        p.migrate("Same columns", crm.query("SELECT * FROM events").table("events").upsert("id")
                .createTable(true)
                .cursorColumn("id")
                .cursorNullPolicy(CursorNullPolicy.WARN)
                .driftPolicy(DriftPolicy.IGNORE));
        return p;
    }

    private static Pipeline migrateDbtOptionsStandalone() {
        Pipeline p = Pipeline.builder("Migrate and dbt").pipelineId("migrate-dbt").build();
        p.migrate("Copy events", Migrate.options()
                .sourceConnId("oltp")
                .targetConnId("dwh")
                .query("SELECT * FROM events")
                .table("events")
                .upsert("id", "updated_at")
                .dialect("postgres")
                .chunkSize(1000)
                .createTable(false)
                .retries(2)
                .retryDelay(Duration.ofMillis(5000))
                .timeout(Duration.ofSeconds(900))
                .pool("dwh")
                .partition(MigratePartition.date("updated_at", "2026-01-01T00:00:00+00:00", "2026-02-01T00:00:00Z",
                        "2026-03-01T00:00:00.000+02:00").maxParallel(2)));
        p.migrate("Copy orders", Migrate.options()
                .sourceUri("postgres://oltp:5432/shop")
                .targetUri("postgres://dwh:5432/shop")
                .query("SELECT * FROM orders")
                .table("orders")
                .upsert("ID")
                .partition(MigratePartition.numeric("id", 0, 1_000_000, 2.5e6)));
        Map<String, Object> nested = new LinkedHashMap<>();
        nested.put("b", 2);
        nested.put("a", Arrays.asList(1, "x", null));
        Map<String, Object> vars = new LinkedHashMap<>();
        vars.put("run_date", "2026-10-14");
        vars.put("full_refresh", true);
        vars.put("nested", nested);
        vars.put("rate", 0.5);
        vars.put("whole", 3.0);
        vars.put("big", 1e16);
        vars.put("small", 1e-05);
        vars.put("city", "Maputo caf\u00e9");
        DatasetRef models = p.dbt("Models", Dbt.options()
                .command(DbtCommand.BUILD)
                .projectDir("/app/dbt")
                .target("prod")
                .select("marts")
                .profilesDir("/app/profiles")
                .vars(vars)
                .connId("dwh")
                .targetSchema("analytics")
                .outputModel("orders")
                .retries(1)
                .pool("dwh"));
        p.notify("Done", models, Notify.webhook("https://hooks.example.com/dbt"));
        return p;
    }

    private static Pipeline call() {
        Pipeline p = Pipeline.builder("Nightly")
                .pipelineId("nightly")
                .onNodeFailure("https://hooks.example/node")
                .build();
        DatasetRef result = p.call("Orders", Call.pipeline("load-orders")
                .params(Map.of("day", "${run.date}", "batch", 20261014, "full", true))
                .retries(2)
                .retryDelay(Duration.ofSeconds(5)));
        p.sinkFile("Seed", result, SinkFile.options()
                .path("/data/seed.sql")
                .format("sql")
                .table("runs")
                .dialect("postgres")
                .createTable(true)
                .batchSize(50));
        return p;
    }

    private static Pipeline stepsThatStandAlone() {
        Pipeline p = Pipeline.builder("Nightly jobs").pipelineId("nightly-jobs").build();
        p.bash("Vacuum", Bash.options().command("vacuum.sh"));
        p.dbt("Models", Dbt.options().projectDir("/dbt"));
        p.plugin("Refresh", Plugin.action("acme_refresh").config(Map.of("conn_id", "acme")));
        p.call("Orders", Call.pipeline("load-orders").retries(3, Backoff.LINEAR));
        return p;
    }

    private static Pipeline callDefaults() {
        Pipeline regions = Pipeline.builder("Load Regions").build();
        Pipeline p = Pipeline.builder("Nightly")
                .pipelineId("nightly")
                .onFailure("https://hooks.example/run")
                .onNodeFailure(Hook.slack("https://hooks.slack.example/x").disabled().extra(Map.of("channel", "#etl")))
                .build();
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("note", "a \"b\" \u00e9");
        params.put("empty", "");
        params.put("none", null);
        params.put("off", false);
        params.put("rate", 0.5);
        params.put("whole", 3.0);
        params.put("big", BigInteger.TWO.pow(70));
        params.put("days", Arrays.asList(1, "x", null, Map.of("b", List.of(true, 1e-05), "a", "\u00e9")));
        params.put("nested", Map.of());
        DatasetRef first = p.call("Regions", Call.pipeline(regions));
        DatasetRef second = first.then(p.call("Orders", Call.pipeline("load-orders").params(params)));
        p.call("Clean up", Call.pipeline("clean-up").params(Map.of()));
        DatasetRef report = first.then(p.call("Report", Call.pipeline("build-report").nodeKey("report")));
        second.then(report);
        p.sinkFile("Runs", report, SinkFile.options().path("/data/runs.sql").format("sql"));
        p.sinkFile("Plain", report, SinkFile.options().path("/data/plain.sql").format("sql").createTable(false));
        return p;
    }

    private static Pipeline dependencies() {
        Pipeline p = Pipeline.builder("Report")
                .pipelineId("report")
                .enabled(false)
                .params(Map.of("region", "emea", "day", 20261014, "full", true))
                .dependsOn("customers")
                .dependsOn(Pipeline.builder("Orders").pipelineId("orders").build())
                .dependsOn(Dependency.trigger("stock").whenPaused(true),
                        Dependency.gate("rates").state(DependencyState.COMPLETED).within(Duration.ofHours(1)))
                .build();
        DatasetRef rows = p.plugin("Read", Plugin.source("source_acme", "orders")
                .config(Map.of("region", "${param.region}")));
        DatasetRef clean = p.plugin("Clean", rows, Plugin.transform("acme_clean"));
        p.sinkFile("Save", clean, SinkFile.options().path("/data/report.csv").format("csv"));
        return p;
    }

    private static Pipeline sourceApiProfiles() {
        Pipeline p = Pipeline.builder("Profiles").pipelineId("profiles").build();
        SourceApi items = SourceApi.options().url("https://api.example.com/items");
        DatasetRef safe = p.sourceApi("Safe", items.profile(ExecutionProfile.publicApiSafe()));
        DatasetRef safeCursor = p.sourceApi("Safe cursor", items.profile(ExecutionProfile.publicApiSafe())
                .pagination(Pagination.cursor("next", "after")));
        DatasetRef fast = p.sourceApi("Fast", items.profile(ExecutionProfile.highThroughput(20))
                .pagination(Pagination.numbered("page")));
        DatasetRef strict = p.sourceApi("Strict", items.profile(ExecutionProfile.strict())
                .pagination(Pagination.offset(100)));
        DatasetRef strictCursor = p.sourceApi("Strict cursor", items.profile(ExecutionProfile.strict())
                .pagination(Pagination.cursor("next", "after")));
        DatasetRef safeChanged = p.sourceApi("Safe changed", items
                .retries(5)
                .retryDelay(Duration.ofMillis(250))
                .timeout(Duration.ofSeconds(90))
                .pool("api")
                .pagination(Pagination.offset(100))
                .profile(ExecutionProfile.publicApiSafe()
                        .requestsPerSecond(0.5).maxConcurrency(4).checkpointEvery(50)));
        DatasetRef fastChanged = p.sourceApi("Fast changed", items
                .profile(ExecutionProfile.highThroughput(20).maxConcurrency(3).checkpointEvery(5))
                .pagination(Pagination.offset(100).execution(PageExecution.options()
                        .maxConcurrency(6).pageMaxRetries(1).pageRetryBackoff(Backoff.LINEAR)))
                .retries(1, Backoff.FIXED));
        DatasetRef strictChanged = p.sourceApi("Strict changed", items
                .profile(ExecutionProfile.strict().requestsPerSecond(2.5).checkpointEvery(20))
                .pagination(Pagination.numbered("page").execution(PageExecution.options().maxConcurrency(2)))
                .timeout(Duration.ofSeconds(10)));
        p.union("All", safe, safeCursor, fast, strict, strictCursor, safeChanged, fastChanged, strictChanged);
        return p;
    }

    private static Pipeline sourceApiResponses() {
        Pipeline p = Pipeline.builder("Responses").pipelineId("responses").build();
        String url = "https://api.example.com/items";
        NodeRef total = p.sourceApi("Total", SourceApi.scalar("meta.total")
                .url("/items/search")
                .method("POST")
                .headers(Map.of("X-Api-Key", "${secret.items_key}", "Accept", "application/json"))
                .params(Map.of("status", "active"))
                .body(Map.of("query", "{ items { total } }", "limit", 1))
                .connId("items_api")
                .sourceType("rest")
                .retries(2, Backoff.FIXED)
                .retryDelay(Duration.ofMillis(1500))
                .timeout(Duration.ofSeconds(45))
                .pool("api"));
        NodeRef count = p.sourceApi("Count", SourceApi.scalar().url(url + "/count"));
        NodeRef first = p.sourceApi("First", SourceApi.scalar("0").url(url));
        DatasetRef customers = p.sourceFile("Customers", SourceFile.options().path("/data/customers.csv"));
        NodeRef balance = p.sourceApi("Balance", SourceApi.scalar("balance")
                .url("https://api.example.com/customers/${item.id}")
                .map(NodeMap.over(customers).key("id").maxParallel(2)));
        p.union("Values", total, count, first, balance);
        NodeRef logo = p.sourceApi("Logo", SourceApi.artifact().url("https://example.com/logo.png"));
        NodeRef export = p.sourceApi("Export", SourceApi.artifact()
                .url("/items/export")
                .method("POST")
                .headers(Map.of("Accept", "application/zip"))
                .params(Map.of("format", "zip"))
                .body(List.of("a", 1))
                .connId("items_api")
                .sourceType("rest")
                .retries(1)
                .timeout(Duration.ofMinutes(5))
                .pool("api")
                .nodeKey("export"));
        p.union("Files", logo, export);
        return p;
    }

    private static Pipeline dependenciesDefaults() {
        Map<String, Object> params = new LinkedHashMap<>();
        params.put("none", null);
        params.put("note", "\u00e9");
        params.put("days", List.of(1, "x"));
        params.put("rate", 0.5);
        params.put("empty", "");
        Pipeline p = Pipeline.builder("Shop Report")
                .params(params)
                .dependsOn(Pipeline.builder("Load Regions").build())
                .dependsOn("customers")
                .dependsOn(
                        Dependency.gate("stock"),
                        Dependency.trigger(Pipeline.builder("Load Rates").build()),
                        Dependency.gate("audit").state(DependencyState.FAILED).within(Duration.ofDays(1)),
                        Dependency.trigger("cleanup").state(DependencyState.COMPLETED))
                .build();
        Map<String, Object> rule = new LinkedHashMap<>();
        rule.put("max", 10);
        rule.put("min", null);
        DatasetRef events = p.plugin("Events", Plugin.source("acme_events", "events").nodeKey("events"));
        DatasetRef clean = events.then(p.plugin("Clean", Plugin.transform("acme_clean")
                .config(Map.of("rules", List.of(rule), "strict", false))));
        p.plugin("Save", clean, Plugin.sink("sink_acme", "copy").config(Map.of("stream", "other")));
        p.sourceFile("Read", SourceFile.options().path("/in.csv"))
                .then(p.plugin("Save", Plugin.sink("sink_acme", "files")));
        return p;
    }

    private static Pipeline sinkApiBody() {
        Pipeline p = Pipeline.builder("Event Push").pipelineId("event-push").build();
        DatasetRef events = p.sourceDb("Events", SourceDb.options().query("SELECT * FROM events").connId("events_db"));
        Map<String, Object> meta = new LinkedHashMap<>();
        meta.put("version", 2);
        meta.put("tags", Arrays.asList("a", null));
        meta.put("live", true);
        p.sinkApi("Post", events, SinkApi.options()
                .url("/events")
                .body(Map.of("source", "brokoli", "events", "{{rows}}", "meta", meta))
                .connId("events_api"));
        p.sinkApi("Bulk", events, SinkApi.options()
                .url("https://bulk.example.com/load")
                .method("PUT")
                .body(List.of("{{rows}}"))
                .batchSize(500));
        return p;
    }

    private static String read(Path directory, String name) throws IOException {
        return Files.readString(directory.resolve(name), StandardCharsets.UTF_8);
    }
}
