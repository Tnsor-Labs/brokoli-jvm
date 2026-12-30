package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigrateTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesItsOptionsInThePythonSdksOrderWithThePartitionAfterTheRetries() {
        Pipeline p = Pipeline.builder("Copy").build();

        p.migrate("Copy", Migrate.options()
                .pool("dwh")
                .partition(MigratePartition.numeric("id", 0, 10).maxParallel(2))
                .timeout(Duration.ofSeconds(900))
                .retryDelay(Duration.ofMillis(5000))
                .retries(2)
                .createTable(false)
                .chunkSize(1000)
                .dialect("postgres")
                .upsert("id")
                .targetConnId("dwh")
                .sourceConnId("oltp")
                .table("t")
                .query("SELECT 1"));

        assertThat(node(p).path("config").toString()).isEqualTo("""
                {"source_uri":"","dest_uri":"","source_query":"SELECT 1","dest_table":"t","mode":"upsert",\
                "source_conn_id":"oltp","dest_conn_id":"dwh","key_columns":["id"],"dialect":"postgres",\
                "chunk_size":1000,"create_table":false,"max_retries":2,"retry_backoff":"exponential",\
                "retry_delay":5000,"timeout":900,"partition":{"column":"id","strategy":"numeric",\
                "boundaries":[0,10],"max_parallel":2},"pool":"dwh"}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void writesTheSourceTheQueryTheTargetAndTheModeEvenWhenEmptyAsThePythonSdkDoes() {
        Pipeline p = Pipeline.builder("Copy").build();

        p.migrate("Plain", Migrate.options());

        assertThat(node(p).path("config").toString()).isEqualTo("""
                {"source_uri":"","dest_uri":"","source_query":"","dest_table":"","mode":"append"}""");
        assertThat(node(p).path("capabilities").toString()).isEqualTo("""
                ["source","dataset-output"]""");
    }

    @Test
    void writesTheUrisOfEachSide() {
        Pipeline p = Pipeline.builder("Copy").build();

        p.migrate("Copy", Migrate.options().sourceUri("postgres://oltp:5432/shop")
                .targetUri("postgres://dwh:5432/shop").query("SELECT * FROM orders").table("orders")
                .mode(WriteMode.OVERWRITE));

        assertThat(node(p).path("config").toString()).isEqualTo("""
                {"source_uri":"postgres://oltp:5432/shop","dest_uri":"postgres://dwh:5432/shop",\
                "source_query":"SELECT * FROM orders","dest_table":"orders","mode":"overwrite"}""");
    }

    @Test
    void refusesAnUpsertIntoAClickHouseTargetUriAndLeavesThePipelineAsItWas() {
        Pipeline p = Pipeline.builder("Copy").build();
        String before = p.toJson();

        assertThatThrownBy(() -> p.migrate("Copy", Migrate.options().sourceUri("postgres://oltp:5432/shop")
                .query("SELECT 1").table("t").targetUri("clickhouse://db:9000/events").upsert("id")))
                .isInstanceOf(PipelineException.class)
                .hasMessage("migrate Copy: the target URI is a ClickHouse database, which has no upsert: a"
                        + " ReplacingMergeTree table removes duplicate rows only when it merges; append into one"
                        + " instead");
        assertThat(p.toJson()).isEqualTo(before);
    }

    @ParameterizedTest
    @CsvSource({
            "clickhouse://db:9000/events, APPEND",
            "clickhouse://db:9000/events, OVERWRITE",
            "bigquery://project/shop, UPSERT",
            "snowflake://acct/shop, APPEND",
            "redshift://cluster:5439/dev, OVERWRITE",
            "oracle://db:1521/orcl, APPEND",
            "databricks://token@host/sql, UPSERT"})
    void writesEveryOtherTargetUriAndLeavesItToTheServer(String uri, WriteMode mode) {
        Pipeline p = Pipeline.builder("Copy").build();
        Migrate options = Migrate.options().sourceUri("postgres://oltp:5432/shop").query("SELECT 1").table("t")
                .targetUri(uri);

        p.migrate("Copy", mode == WriteMode.UPSERT ? options.upsert("id") : options.mode(mode));

        assertThat(node(p).path("config").path("dest_uri").stringValue()).isEqualTo(uri);
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void readsFromAnyDatabaseAndWritesThroughAConnection() {
        Pipeline p = Pipeline.builder("Copy").build();

        p.migrate("Read", Migrate.options().sourceUri("clickhouse://db:9000/events").query("SELECT 1").table("t")
                .targetUri("postgres://dwh:5432/shop").upsert("id"));
        p.migrate("Through", Migrate.options().sourceUri("oracle://db:1521/orcl").query("SELECT 1").table("t")
                .targetConnId("clickhouse").upsert("id"));

        assertThat(p.toJson()).contains("\"source_uri\":\"clickhouse://db:9000/events\"",
                "\"dest_conn_id\":\"clickhouse\"");
    }

    @Test
    void takesTheKeyColumnsWithTheUpsertAndDropsThemForAnotherMode() {
        assertThat(Migrate.options().upsert("id").mode(WriteMode.APPEND).keyColumns()).isEmpty();
        assertThatThrownBy(() -> Migrate.options().mode(WriteMode.UPSERT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("an upsert needs the key columns it matches rows on; give them with upsert(\"id\")"
                        + " instead of mode(WriteMode.UPSERT)");
        assertThatThrownBy(() -> Migrate.options().upsert())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("an upsert needs the key columns it matches rows on; give them with upsert(\"id\")");
        assertThatThrownBy(() -> new Migrate("", "", "", "", WriteMode.APPEND, List.of("id"), Optional.empty(),
                Optional.empty(), Optional.empty(), OptionalInt.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), OptionalInt.empty(), Optional.empty(), NodeOptions.defaults()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the key columns [id] are only written for an upsert or a cdc, but the mode is append");
    }

    @Test
    void refusesAChunkSizeThatIsNotPositive() {
        assertThatThrownBy(() -> Migrate.options().chunkSize(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the chunk size 0 is not positive");
        assertThat(Migrate.options().chunkSize(1).chunkSize()).hasValue(1);
    }

    @Test
    void refusesAPartitionedCopyARetriedRangeCouldDuplicateRowsIn() {
        Pipeline p = Pipeline.builder("Copy").build();
        MigratePartition byId = MigratePartition.numeric("id", 0, 10);
        String before = p.toJson();

        assertThatThrownBy(() -> p.migrate("Copy", Migrate.options().partition(byId)))
                .isInstanceOf(PipelineException.class)
                .hasMessage("migrate Copy: a partitioned copy must be an upsert, so a retried range cannot duplicate"
                        + " rows, but the mode is append; give the key columns with upsert(\"id\")");
        assertThatThrownBy(() -> p.migrate("Copy", Migrate.options().upsert("order_id", "line").partition(byId)))
                .isInstanceOf(PipelineException.class)
                .hasMessage("migrate Copy: the partition column id must be one of the key columns [order_id, line]");
        assertThatThrownBy(() -> p.migrate("Copy", Migrate.options().upsert("id").createTable(true)
                .partition(byId)))
                .isInstanceOf(PipelineException.class)
                .hasMessage("migrate Copy: a partitioned copy writes into a table that already exists, so it cannot"
                        + " create the table");
        assertThat(p.toJson()).isEqualTo(before);

        p.migrate("Copy", Migrate.options().partition(byId).upsert("ID").createTable(false));
        assertThat(node(p).path("id").stringValue()).isEqualTo("copy_1");
        assertThat(Migrate.options().upsert("id").createTable(true).createTable()).hasValue(true);
    }

    @Test
    void writesWhatEachRunReadsBetweenTheTableAndTheRetriesAsThePythonSdkDoes() {
        Pipeline p = Pipeline.builder("Copy").build();

        p.migrate("Copy", copy()
                .pool("dwh")
                .retries(2)
                .dedupPolicy(DedupPolicy.FAIL)
                .routeRejects(true)
                .driftPolicy(DriftPolicy.IGNORE)
                .cursorNullPolicy(CursorNullPolicy.WARN)
                .cursorColumn("updated_at")
                .createTable(true)
                .upsert("id"));

        assertThat(node(p).path("config").toString()).isEqualTo("""
                {"source_uri":"","dest_uri":"","source_query":"SELECT * FROM orders","dest_table":"orders",\
                "mode":"upsert","source_conn_id":"oltp","dest_conn_id":"dwh","key_columns":["id"],\
                "create_table":true,"incremental":true,"cursor_column":"updated_at","cursor_null_policy":"warn",\
                "drift_policy":"ignore","route_rejects":true,"dedup_policy":"fail","max_retries":2,\
                "retry_backoff":"exponential","pool":"dwh"}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
        assertThat(p.validate()).isEmpty();
    }

    @Test
    void followsATableWithItsKeyColumnsInAnyModeAndReadsAllOfItUnlessThereIsAQuery() {
        Pipeline p = Pipeline.builder("Copy").build();
        Migrate follow = copy().query("").cdc("public.orders", "id", "line").cdcMaxBatch(500)
                .deletePolicy(DeletePolicy.SOFT_DELETE);

        p.migrate("Follow", follow);
        p.migrate("Replace", follow.mode(WriteMode.OVERWRITE));
        p.migrate("Merge", follow.upsert("id").query("SELECT id FROM public.orders"));

        assertThat(JSON.readTree(p.toJson()).path("nodes").valueStream()
                .map(node -> node.path("config").toString())).containsExactly("""
                {"source_uri":"","dest_uri":"","source_query":"SELECT * FROM public.orders","dest_table":"orders",\
                "mode":"append","source_conn_id":"oltp","dest_conn_id":"dwh","key_columns":["id","line"],\
                "delete_policy":"soft_delete","cdc":true,"source_table":"public.orders","cdc_max_batch":500}""", """
                {"source_uri":"","dest_uri":"","source_query":"SELECT * FROM public.orders","dest_table":"orders",\
                "mode":"overwrite","source_conn_id":"oltp","dest_conn_id":"dwh","key_columns":["id","line"],\
                "delete_policy":"soft_delete","cdc":true,"source_table":"public.orders","cdc_max_batch":500}""", """
                {"source_uri":"","dest_uri":"","source_query":"SELECT id FROM public.orders","dest_table":"orders",\
                "mode":"upsert","source_conn_id":"oltp","dest_conn_id":"dwh","key_columns":["id"],\
                "delete_policy":"soft_delete","cdc":true,"source_table":"public.orders","cdc_max_batch":500}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    static Stream<Arguments> optionsThatCannotGoTogether() {
        MigratePartition byId = MigratePartition.numeric("id", 0, 10);
        String partitioned = "a partitioned copy cannot have a cursor column, a cdc or a delete policy, which keep one"
                + " state for the whole table";
        Migrate intoSqlite = copy().targetUri("sqlite:///data/shop.db").dedupPolicy(DedupPolicy.FIRST);
        String keepsTheLastRow = "the target URI is a SQLite database, where an upsert always writes the last row of a"
                + " key, so it cannot have the dedup policy first";
        return Stream.of(
                Arguments.of(intoSqlite.upsert("id"), keepsTheLastRow),
                Arguments.of(intoSqlite.cdc("public.orders", "id"), keepsTheLastRow),
                Arguments.of(intoSqlite.upsert("id").deletePolicy(DeletePolicy.SOFT_DELETE), keepsTheLastRow),
                Arguments.of(copy().cursorColumn("updated_at"),
                        "a copy with the cursor column updated_at must be an upsert, because the rows at the last"
                                + " value are read again, but the mode is append; give the key columns with"
                                + " upsert(\"id\")"),
                Arguments.of(copy().upsert("id").cursorColumn("updated_at").deletePolicy(DeletePolicy.SOFT_DELETE),
                        "a delete policy reads the whole source to see which rows left it, so it cannot have the"
                                + " cursor column updated_at"),
                Arguments.of(copy().upsert("id").cursorColumn("updated_at").cdc("public.orders", "id"),
                        "a cdc reads the change log of public.orders, so it cannot have the cursor column updated_at"),
                Arguments.of(copy().deletePolicy(DeletePolicy.SOFT_DELETE),
                        "a delete policy needs key columns to tell rows apart; give them with upsert(\"id\")"),
                Arguments.of(copy().upsert("id").partition(byId).cursorColumn("id"), partitioned),
                Arguments.of(copy().upsert("id").partition(byId).cdc("public.orders", "id"), partitioned),
                Arguments.of(copy().upsert("id").partition(byId).deletePolicy(DeletePolicy.SOFT_DELETE),
                        partitioned),
                Arguments.of(copy().targetUri("clickhouse://db:9000/events").cdc("public.orders", "id"),
                        "a cdc writes its rows with an upsert, and the target URI is a ClickHouse database, which has"
                                + " none"),
                Arguments.of(copy().targetUri("clickhouse://db:9000/events").deletePolicy(DeletePolicy.SOFT_DELETE),
                        "a delete policy writes its rows with an upsert, and the target URI is a ClickHouse database,"
                                + " which has none"));
    }

    @ParameterizedTest
    @MethodSource("optionsThatCannotGoTogether")
    void refusesOptionsThatCannotGoTogetherAndLeavesThePipelineAsItWas(Migrate options, String reason) {
        Pipeline p = Pipeline.builder("Copy").build();
        String before = p.toJson();

        assertThatThrownBy(() -> p.migrate("Copy", options))
                .isInstanceOf(PipelineException.class)
                .hasMessage("migrate Copy: " + reason);
        assertThat(p.toJson()).isEqualTo(before);
    }

    @Test
    void writesADedupPolicyIntoSqliteThatHasNoEffectOrIsTheOneItKnows() {
        Pipeline p = Pipeline.builder("Copy").build();
        Migrate intoSqlite = copy().targetUri("sqlite:///data/shop.db");

        p.migrate("Append", intoSqlite.dedupPolicy(DedupPolicy.FIRST));
        p.migrate("Upsert", intoSqlite.upsert("id").dedupPolicy(DedupPolicy.LATEST));

        assertThat(JSON.readTree(p.toJson()).path("nodes").valueStream()
                .map(node -> node.path("config").path("dedup_policy").stringValue()))
                .containsExactly("first", "latest");
    }

    @Test
    void refusesACdcWithoutATableOrKeysACursorThatIsNoColumnNameAndABatchThatIsNotPositive() {
        assertThatThrownBy(() -> Migrate.options().cdc(" ", "id"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the source table of a cdc is blank");
        assertThatThrownBy(() -> Migrate.options().cdc("public.orders"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a cdc of public.orders needs the key columns it matches rows on; give them with"
                        + " cdc(\"public.orders\", \"id\")");
        for (String column : List.of("", "o.updated_at", "1st", "${param.cursor}")) {
            assertThatThrownBy(() -> Migrate.options().cursorColumn(column))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the cursor column " + column + " is not a simple SQL identifier: letters, digits and"
                            + " underscores, not starting with a digit");
        }
        assertThatThrownBy(() -> Migrate.options().cdcMaxBatch(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the cdc max batch 0 is not positive");
        assertThat(Migrate.options().cdcMaxBatch(1).cdcMaxBatch()).hasValue(1);
    }

    @Test
    void refusesANullValue() {
        assertThatThrownBy(() -> Migrate.options().cursorColumn(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("cursorColumn");
        assertThatThrownBy(() -> Migrate.options().cursorNullPolicy(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("cursorNullPolicy");
        assertThatThrownBy(() -> Migrate.options().driftPolicy(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("driftPolicy");
        assertThatThrownBy(() -> Migrate.options().dedupPolicy(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("dedupPolicy");
        assertThatThrownBy(() -> Migrate.options().deletePolicy(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("deletePolicy");
        assertThatThrownBy(() -> Migrate.options().cdc(null, "id"))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("sourceTable");
        assertThatThrownBy(() -> Migrate.options().sourceConnId(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("sourceConnId");
        assertThatThrownBy(() -> Migrate.options().targetConnId(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("targetConnId");
        assertThatThrownBy(() -> Migrate.options().dialect(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("dialect");
        assertThatThrownBy(() -> Migrate.options().query(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("query");
        assertThatThrownBy(() -> Pipeline.builder("Copy").build().migrate(null, Migrate.options()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("name");
    }

    private static Migrate copy() {
        return Migrate.options().sourceConnId("oltp").targetConnId("dwh").query("SELECT * FROM orders").table("orders");
    }

    private static JsonNode node(Pipeline p) {
        return JSON.readTree(p.toJson()).path("nodes").get(0);
    }
}
