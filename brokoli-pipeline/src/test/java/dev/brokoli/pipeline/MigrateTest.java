package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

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

    @ParameterizedTest
    @CsvSource({
            "snowflake://acct/shop, APPEND, a Snowflake database",
            "redshift://cluster:5439/dev, OVERWRITE, a Redshift database",
            "oracle://db:1521/orcl, APPEND, an Oracle database",
            "databricks://token@host/sql, UPSERT, a Databricks database",
            "clickhouse://db:9000/events, UPSERT, a ClickHouse database"})
    void refusesATargetUriOfADatabaseTheServerDoesNotWriteToAndLeavesThePipelineAsItWas(String uri, WriteMode mode,
            String database) {
        Pipeline p = Pipeline.builder("Copy").build();
        String before = p.toJson();
        Migrate options = Migrate.options().sourceUri("postgres://oltp:5432/shop").query("SELECT 1").table("t")
                .targetUri(uri);

        assertThatThrownBy(() -> p.migrate("Copy", mode == WriteMode.UPSERT ? options.upsert("id")
                : options.mode(mode)))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("migrate Copy: the target URI is " + database + ", which ");
        assertThat(p.toJson()).isEqualTo(before);
    }

    @Test
    void readsFromADatabaseTheServerDoesNotWriteToAndWritesThroughAConnection() {
        Pipeline p = Pipeline.builder("Copy").build();

        p.migrate("Read", Migrate.options().sourceUri("snowflake://acct/shop").query("SELECT 1").table("t")
                .targetUri("clickhouse://db:9000/events"));
        p.migrate("Through", Migrate.options().sourceUri("oracle://db:1521/orcl").query("SELECT 1").table("t")
                .targetConnId("snowflake").upsert("id"));

        assertThat(p.toJson()).contains("\"dest_uri\":\"clickhouse://db:9000/events\"",
                "\"dest_conn_id\":\"snowflake\"");
        assertThatThrownBy(() -> p.migrate("Oracle", Migrate.options().targetUri("oracle://db:1521/orcl")))
                .isInstanceOf(PipelineException.class)
                .hasMessage("migrate Oracle: the target URI is an Oracle database, which the server only reads from,"
                        + " because the SQL it writes is not yet the SQL Oracle takes");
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
                NodeOptions.defaults()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the key columns [id] are only written for an upsert, but the mode is append");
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
    void refusesANullValue() {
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

    private static JsonNode node(Pipeline p) {
        return JSON.readTree(p.toJson()).path("nodes").get(0);
    }
}
