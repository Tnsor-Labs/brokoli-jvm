package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SinkDbTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesItsOptionsInThePythonSdksOrderWithTheRetriesBeforeCreatingTheTable() {
        Pipeline p = Pipeline.builder("Load").build();

        p.sinkDb("Load", SinkDb.options()
                .pool("warehouse")
                .dedupPolicy(DedupPolicy.FIRST)
                .tableEngine("ReplacingMergeTree")
                .createTable(true)
                .timeout(Duration.ofMinutes(5))
                .retries(2)
                .truncate(false)
                .upsert("id", "updated_at")
                .uri("postgres://db:5432/events")
                .connId("warehouse")
                .table("events"));

        assertThat(config(p).toString()).isEqualTo("""
                {"table":"events","mode":"upsert","conn_id":"warehouse","uri":"postgres://db:5432/events",\
                "key_columns":["id","updated_at"],"truncate":false,"max_retries":2,"retry_backoff":"exponential",\
                "timeout":300,"create_table":true,"table_engine":"ReplacingMergeTree","dedup_policy":"first",\
                "pool":"warehouse"}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void appendsByDefaultAndWritesItsInput() {
        Pipeline p = Pipeline.builder("Load").build();
        DatasetRef rows = p.sourceDb("Orders", SourceDb.options().query("SELECT 1"));

        p.sinkDb("Load", rows, SinkDb.options().table("orders"));

        JsonNode ir = JSON.readTree(p.toJson());
        assertThat(ir.path("nodes").get(1).path("config").toString()).isEqualTo("""
                {"table":"orders","mode":"append"}""");
        assertThat(ir.path("nodes").get(1).path("capabilities")).isEqualTo(JSON.readTree("""
                ["sink"]"""));
        assertThat(ir.path("edges")).isEqualTo(JSON.readTree("""
                [{"from":"orders_1","to":"load_1"}]"""));
    }

    @Test
    void dropsTheKeyColumnsWhenAnUpsertBecomesAnOverwrite() {
        Pipeline p = Pipeline.builder("Load").build();

        p.sinkDb("Load", SinkDb.options().table("orders").upsert("id").mode(WriteMode.OVERWRITE));

        assertThat(config(p).toString()).isEqualTo("""
                {"table":"orders","mode":"overwrite"}""");
    }

    @Test
    void refusesAnUpsertWithoutKeyColumns() {
        assertThatThrownBy(() -> SinkDb.options().upsert())
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("an upsert needs the key columns it matches rows on; give them with upsert(\"id\")");
        assertThatThrownBy(() -> SinkDb.options().mode(WriteMode.UPSERT))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("an upsert needs the key columns it matches rows on; give them with upsert(\"id\")"
                        + " instead of mode(WriteMode.UPSERT)");
    }

    @Test
    void refusesKeyColumnsForAModeThatIsNotAnUpsert() {
        assertThatThrownBy(() -> new SinkDb("orders", WriteMode.APPEND, List.of("id"), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), NodeOptions.defaults()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the key columns [id] are only written for an upsert, but the mode is append");
    }

    @Test
    void refusesAnUpsertIntoAClickHouseUriAndLeavesThePipelineAsItWas() {
        Pipeline p = Pipeline.builder("Load").build();
        DatasetRef rows = p.sourceDb("Orders", SourceDb.options().query("SELECT 1"));
        SinkDb options = SinkDb.options().table("t").uri("clickhouse://db:9000/events").upsert("id");
        String refusal = "sink_db Load: the URI is a ClickHouse database, which has no upsert: a ReplacingMergeTree"
                + " table removes duplicate rows only when it merges; append into one instead";
        String before = p.toJson();

        assertThatThrownBy(() -> p.sinkDb("Load", rows, options))
                .isInstanceOf(PipelineException.class)
                .hasMessage(refusal);
        assertThatThrownBy(() -> p.sinkDb("Load", options))
                .isInstanceOf(PipelineException.class)
                .hasMessage(refusal);
        assertThat(p.toJson()).isEqualTo(before);
    }

    @ParameterizedTest
    @CsvSource({
            "sqlite:///data/shop.db, FIRST, first",
            "sqlite:///data/shop, FAIL, fail",
            "/data/shop.db, FAIL, fail",
            "/data/shop.sqlite, FIRST, first"})
    void refusesADedupPolicySqliteDoesNotKnowAndLeavesThePipelineAsItWas(String uri, DedupPolicy policy,
            String written) {
        Pipeline p = Pipeline.builder("Load").build();
        String before = p.toJson();

        assertThatThrownBy(() -> p.sinkDb("Load", SinkDb.options().table("t").uri(uri).upsert("id")
                .dedupPolicy(policy)))
                .isInstanceOf(PipelineException.class)
                .hasMessage("sink_db Load: the URI is a SQLite database, where an upsert always writes the last row of"
                        + " a key, so it cannot have the dedup policy " + written);
        assertThat(p.toJson()).isEqualTo(before);
    }

    @ParameterizedTest
    @CsvSource({
            "sqlite:///data/shop.db, UPSERT, LATEST",
            "/data/shop.db, UPSERT, LATEST",
            "sqlite:///data/shop.db, APPEND, FIRST",
            "/data/shop.db, OVERWRITE, FAIL",
            "postgres://db:5432/shop.db, UPSERT, FIRST",
            "mysql://db:3306/shop.sqlite, UPSERT, FAIL",
            "shop, UPSERT, FIRST"})
    void writesEveryOtherDedupPolicy(String uri, WriteMode mode, DedupPolicy policy) {
        Pipeline p = Pipeline.builder("Load").build();

        p.sinkDb("Load", written(SinkDb.options().table("t").uri(uri).dedupPolicy(policy), mode));

        assertThat(config(p).path("dedup_policy").stringValue()).isEqualTo(policy.irValue());
    }

    @Test
    void writesADedupPolicyForAConnectionWhoseDatabaseOnlyTheServerKnows() {
        Pipeline p = Pipeline.builder("Load").build();

        p.sinkDb("Load", SinkDb.options().table("t").connId("dwh").upsert("id").dedupPolicy(DedupPolicy.FAIL));

        assertThat(config(p).toString()).isEqualTo("""
                {"table":"t","mode":"upsert","conn_id":"dwh","key_columns":["id"],"dedup_policy":"fail"}""");
    }

    @ParameterizedTest
    @CsvSource({
            "clickhouse://db:9000/events, APPEND",
            "clickhouse://db:9000/events, OVERWRITE",
            "postgres://db:5432/shop, UPSERT",
            "mysql://db:3306/shop, UPSERT",
            "bigquery://project/shop, UPSERT",
            "snowflake://acct/shop, APPEND",
            "oracle://db:1521/orcl, OVERWRITE",
            "databricks://token@host/sql, APPEND",
            "redshift://cluster:5439/dev, UPSERT",
            "ClickHouse://db:9000/events, UPSERT",
            "' clickhouse://db:9000/events', UPSERT",
            "clickhouse:/db:9000/events, UPSERT",
            "clickhouse, UPSERT",
            "'${secret.warehouse_uri}', UPSERT"})
    void writesEveryOtherUriAndLeavesItToTheServer(String uri, WriteMode mode) {
        Pipeline p = Pipeline.builder("Load").build();
        DatasetRef rows = p.sourceDb("Orders", SourceDb.options().query("SELECT 1"));

        p.sinkDb("Load", rows, written(SinkDb.options().table("t").uri(uri), mode));

        assertThat(JSON.readTree(p.toJson()).path("nodes").get(1).path("config").path("uri").stringValue())
                .isEqualTo(uri);
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void writesAConnectionWhateverDatabaseTheServerFindsBehindIt() {
        Pipeline p = Pipeline.builder("Load").build();

        p.sinkDb("Load", SinkDb.options().table("t").connId("snowflake").upsert("id"));

        assertThat(config(p).toString()).isEqualTo("""
                {"table":"t","mode":"upsert","conn_id":"snowflake","key_columns":["id"]}""");
    }

    private static SinkDb written(SinkDb options, WriteMode mode) {
        return mode == WriteMode.UPSERT ? options.upsert("id") : options.mode(mode);
    }

    private static JsonNode config(Pipeline p) {
        return JSON.readTree(p.toJson()).path("nodes").get(0).path("config");
    }
}
