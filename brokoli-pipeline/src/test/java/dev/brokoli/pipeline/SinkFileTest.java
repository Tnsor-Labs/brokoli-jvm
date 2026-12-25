package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SinkFileTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesTheOptionsOfAnSqlFileInThePythonSdksOrder() {
        Pipeline p = Pipeline.builder("Seed").build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/in.csv"));

        p.sinkFile("Seed", rows, SinkFile.options().path("/out.sql").format("sql").batchSize(50).createTable(true)
                .dialect("postgres").table("customers").connId("lake").compress("gzip").retries(1));

        assertThat(JSON.readTree(p.toJson()).path("nodes").get(1).path("config").toString()).startsWith("""
                {"path":"/out.sql","format":"sql","compress":"gzip","conn_id":"lake","table":"customers",\
                "dialect":"postgres","create_table":true,"batch_size":50,""");
    }

    @Test
    void refusesABatchSizeThatIsNotPositive() {
        assertThat(SinkFile.options().batchSize(1).batchSize()).hasValue(1);
        assertThatThrownBy(() -> SinkFile.options().batchSize(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("batch size 0 is not positive");
    }
}
