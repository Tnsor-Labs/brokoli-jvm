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
                "timeout":300,"create_table":true,"table_engine":"ReplacingMergeTree","pool":"warehouse"}""");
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
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NodeOptions.defaults()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the key columns [id] are only written for an upsert, but the mode is append");
    }

    @ParameterizedTest
    @CsvSource({
            "snowflake://acct/shop, APPEND, a Snowflake database",
            "oracle://db:1521/orcl, OVERWRITE, an Oracle database",
            "databricks://token@host/sql, APPEND, a Databricks database",
            "redshift://cluster:5439/dev, UPSERT, a Redshift database",
            "clickhouse://db:9000/events, UPSERT, a ClickHouse database"})
    void refusesTheUriOfADatabaseTheServerDoesNotWriteToAndLeavesThePipelineAsItWas(String uri, WriteMode mode,
            String database) {
        Pipeline p = Pipeline.builder("Load").build();
        DatasetRef rows = p.sourceDb("Orders", SourceDb.options().query("SELECT 1"));
        String before = p.toJson();

        assertThatThrownBy(() -> p.sinkDb("Load", rows, written(SinkDb.options().table("t").uri(uri), mode)))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("sink_db Load: the URI is " + database + ", which ");
        assertThatThrownBy(() -> p.sinkDb("Load", written(SinkDb.options().table("t").uri(uri), mode)))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("sink_db Load: the URI is " + database + ", which ");
        assertThat(p.toJson()).isEqualTo(before);
    }

    @ParameterizedTest
    @CsvSource({
            "clickhouse://db:9000/events, APPEND",
            "clickhouse://db:9000/events, OVERWRITE",
            "postgres://db:5432/shop, UPSERT",
            "mysql://db:3306/shop, UPSERT",
            "bigquery://project/shop, UPSERT",
            "Snowflake://acct/shop, APPEND",
            "' snowflake://acct/shop', APPEND",
            "databricks:/token@host/sql, APPEND",
            "oracle, APPEND",
            "'${secret.warehouse_uri}', UPSERT"})
    void writesAUriWhoseSchemeIsNotOneTheServerRefusesAsTheServerReadsIt(String uri, WriteMode mode) {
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

    @Test
    void givesTheServersReasonForEachDatabaseItDoesNotWriteTo() {
        Pipeline p = Pipeline.builder("Load").build();

        assertThatThrownBy(() -> p.sinkDb("Load", SinkDb.options().uri("snowflake://acct/shop")))
                .hasMessage("sink_db Load: the URI is a Snowflake database, which the server only queries, because"
                        + " none of its writes has been proven on Snowflake yet");
        assertThatThrownBy(() -> p.sinkDb("Load", SinkDb.options().uri("oracle://db:1521/orcl")))
                .hasMessage("sink_db Load: the URI is an Oracle database, which the server only reads from, because"
                        + " the SQL it writes is not yet the SQL Oracle takes");
        assertThatThrownBy(() -> p.sinkDb("Load", SinkDb.options().uri("databricks://token@host/sql")))
                .hasMessage("sink_db Load: the URI is a Databricks database, which the server only reads from,"
                        + " because its Databricks driver has no transactions to leave nothing behind when a write"
                        + " fails; read from it with sourceDb and write elsewhere");
        assertThatThrownBy(() -> p.sinkDb("Load", SinkDb.options().uri("redshift://cluster:5439/dev")))
                .hasMessage("sink_db Load: the URI is a Redshift database, which the server only reads from,"
                        + " because it loads rows with COPY FROM STDIN and upserts with INSERT ... ON CONFLICT, and"
                        + " Redshift has neither");
        assertThatThrownBy(() -> p.sinkDb("Load", SinkDb.options().uri("clickhouse://db:9000/events").upsert("id")))
                .hasMessage("sink_db Load: the URI is a ClickHouse database, which has no upsert: a"
                        + " ReplacingMergeTree table removes duplicate rows only when it merges; append into one"
                        + " instead");
    }

    private static SinkDb written(SinkDb options, WriteMode mode) {
        return mode == WriteMode.UPSERT ? options.upsert("id") : options.mode(mode);
    }

    private static JsonNode config(Pipeline p) {
        return JSON.readTree(p.toJson()).path("nodes").get(0).path("config");
    }
}
