package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceApiResponseTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String ITEM = "${item.id}";
    private static final String API = "https://api.example.com/items";

    @Test
    void writesEveryOptionOfAScalarResponseInThePythonSdksOrder() {
        Pipeline p = Pipeline.builder("Items").build();

        NodeRef count = p.sourceApi("Count", SourceApi.scalar("meta.total")
                .pool("api")
                .sourceType("rest")
                .timeout(Duration.ofSeconds(45))
                .retryDelay(Duration.ofMillis(1500))
                .retries(2)
                .params(Map.of("status", "active", "since", "${param.since}"))
                .connId("items_api")
                .body(Map.of("query", "{ items { total } }"))
                .headers(Map.of("X-Api-Key", "${secret.items_key}", "Accept", "application/json"))
                .method("POST")
                .url("/items/search"));

        assertThat(count.nodeId()).isEqualTo("count_1");
        assertThat(config(p, 0).toString()).isEqualTo("""
                {"url":"/items/search","method":"POST","response":"scalar",\
                "headers":{"Accept":"application/json","X-Api-Key":"${secret.items_key}"},\
                "body":{"query":"{ items { total } }"},"conn_id":"items_api",\
                "params":{"since":"${param.since}","status":"active"},"value_path":"meta.total","max_retries":2,\
                "retry_backoff":"exponential","retry_delay":1500,"timeout":45,"source_type":"rest","pool":"api",\
                "_schema_hint":"api_response"}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void writesNoValuePathForAScalarThatIsTheWholeBody() {
        Pipeline p = Pipeline.builder("Items").build();

        p.sourceApi("Count", SourceApi.scalar().url(API));

        assertThat(config(p, 0).toString()).isEqualTo("""
                {"url":"https://api.example.com/items","method":"GET","response":"scalar",\
                "_schema_hint":"api_response"}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void writesEveryOptionOfAnArtifactResponseInThePythonSdksOrder() {
        Pipeline p = Pipeline.builder("Items").build();

        NodeRef export = p.sourceApi("Export", SourceApi.artifact()
                .pool("api")
                .sourceType("rest")
                .timeout(Duration.ofSeconds(45))
                .retryDelay(Duration.ofMillis(1500))
                .retries(2)
                .params(Map.of("format", "zip"))
                .connId("items_api")
                .body(Map.of("days", 7))
                .headers(Map.of("Accept", "application/zip"))
                .method("POST")
                .url("/items/export"));

        assertThat(export.nodeId()).isEqualTo("export_1");
        assertThat(config(p, 0).toString()).isEqualTo("""
                {"url":"/items/export","method":"POST","response":"artifact","headers":{"Accept":"application/zip"},\
                "body":{"days":7},"conn_id":"items_api","params":{"format":"zip"},"max_retries":2,\
                "retry_backoff":"exponential","retry_delay":1500,"timeout":45,"source_type":"rest","pool":"api",\
                "_schema_hint":"api_response"}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void readsAScalarOncePerItem() {
        Pipeline p = Pipeline.builder("Items").build();
        DatasetRef customers = p.sourceFile("Customers", SourceFile.options().path("/data/customers.csv"));

        p.sourceApi("Balance", SourceApi.scalar("balance").url(API + "/" + ITEM)
                .map(NodeMap.over(customers).key("id")));

        JsonNode ir = JSON.readTree(p.toJson());
        assertThat(config(p, 1).path("map").toString()).isEqualTo("""
                {"over":"customers_1","key":"id"}""");
        assertThat(ir.path("edges").toString()).isEqualTo("""
                [{"from":"customers_1","to":"balance_1"}]""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
        assertThat(p.validate()).isEmpty();
    }

    @Test
    void refusesAnItemReferenceTheServerRefuses() {
        Pipeline p = Pipeline.builder("Items").build();
        DatasetRef customers = p.sourceFile("Customers", SourceFile.options().path("/data/customers.csv"));

        assertThatThrownBy(() -> p.sourceApi("Balance", SourceApi.scalar("balance").url(API + "/" + ITEM)))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("source_api Balance: url has an ${item...} reference, which only a node that"
                        + " runs once per item can fill; give the node the collection");
        assertThatThrownBy(() -> p.sourceApi("Balance", SourceApi.scalar(ITEM).url(API)
                .map(NodeMap.over(customers))))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("source_api Balance: ")
                .hasMessageContaining("value_path");
        assertThatThrownBy(() -> p.sourceApi("Export", SourceApi.artifact().url(API)
                .headers(Map.of("X-Customer", ITEM))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_api Export: headers.X-Customer has an ${item...} reference, which only a node that"
                        + " runs once per item can fill, and one with an artifact response cannot: the server cannot"
                        + " combine the files of the items");
    }

    @Test
    void refusesABodyWithAValueThatHasNoJsonForm() {
        Pipeline p = Pipeline.builder("Items").build();

        assertThatThrownBy(() -> p.sourceApi("Count", SourceApi.scalar().body(Map.of("since", Duration.ZERO))))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("source_api Count: body.since is a java.time.Duration");
        assertThatThrownBy(() -> p.sourceApi("Export", SourceApi.artifact().body(Map.of("since", Duration.ZERO))))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("source_api Export: body.since is a java.time.Duration");
    }

    @Test
    void refusesANullValue() {
        Map<String, String> nullValue = Collections.singletonMap("name", null);

        for (Runnable refused : List.<Runnable>of(
                () -> SourceApi.scalar(null),
                () -> SourceApi.scalar().url(null),
                () -> SourceApi.scalar().method(null),
                () -> SourceApi.scalar().headers(nullValue),
                () -> SourceApi.scalar().params(nullValue),
                () -> SourceApi.scalar().body(null),
                () -> SourceApi.scalar().connId(null),
                () -> SourceApi.scalar().sourceType(null),
                () -> SourceApi.scalar().map(null),
                () -> SourceApi.scalar().node(null),
                () -> SourceApi.artifact().url(null),
                () -> SourceApi.artifact().method(null),
                () -> SourceApi.artifact().headers(nullValue),
                () -> SourceApi.artifact().params(nullValue),
                () -> SourceApi.artifact().body(null),
                () -> SourceApi.artifact().connId(null),
                () -> SourceApi.artifact().sourceType(null),
                () -> SourceApi.artifact().node(null))) {
            assertThatThrownBy(refused::run).isInstanceOf(NullPointerException.class);
        }
        assertThat(SourceApi.scalar().valuePath()).isEqualTo(Optional.empty());
    }

    private static JsonNode config(Pipeline p, int node) {
        return JSON.readTree(p.toJson()).path("nodes").get(node).path("config");
    }
}
