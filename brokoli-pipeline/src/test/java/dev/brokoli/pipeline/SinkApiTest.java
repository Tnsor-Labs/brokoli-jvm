package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SinkApiTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesItsOptionsInThePythonSdksOrderWithTheBodyAsATemplateAndTheCredentialsBeforeTheRetries() {
        Pipeline p = Pipeline.builder("Push").build();

        p.sinkApi("Push", SinkApi.options()
                .pool("api")
                .timeout(Duration.ofSeconds(30))
                .retries(1)
                .basicAuth("loader", "${secret.sink_password}")
                .batchSize(250)
                .connId("sink_api")
                .headers(Map.of("X-Source", "brokoli"))
                .body(List.of("{{rows}}"))
                .method("PUT")
                .url("https://sink.example.com/ingest"));

        assertThat(config(p).toString()).isEqualTo("""
                {"url":"https://sink.example.com/ingest","method":"PUT","body_template":["{{rows}}"],\
                "headers":{"X-Source":"brokoli"},\
                "conn_id":"sink_api","batch_size":250,"auth_user":"loader","auth_password":"${secret.sink_password}",\
                "max_retries":1,"retry_backoff":"exponential","timeout":30,"pool":"api"}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void postsByDefaultAndSendsItsInput() {
        Pipeline p = Pipeline.builder("Push").build();
        DatasetRef rows = p.sourceDb("Orders", SourceDb.options().query("SELECT 1"));

        p.sinkApi("Push", rows, SinkApi.options().url("https://sink.example.com/ingest"));

        JsonNode ir = JSON.readTree(p.toJson());
        assertThat(ir.path("nodes").get(1).path("config").toString()).isEqualTo("""
                {"url":"https://sink.example.com/ingest","method":"POST"}""");
        assertThat(ir.path("nodes").get(1).path("capabilities")).isEqualTo(JSON.readTree("""
                ["sink"]"""));
        assertThat(ir.path("edges")).isEqualTo(JSON.readTree("""
                [{"from":"orders_1","to":"push_1"}]"""));
    }

    @Test
    void takesABatchOfOneRowButRefusesABatchSizeThatIsNotPositive() {
        assertThat(SinkApi.options().batchSize(1).batchSize()).hasValue(1);
        assertThatThrownBy(() -> SinkApi.options().batchSize(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("batch size 0 is not positive");
    }

    @Test
    void refusesAUserWithoutAPasswordAndAPasswordWithoutAUser() {
        assertThatThrownBy(() -> new SinkApi("/events", "POST", Map.of(), Optional.empty(), Optional.empty(),
                OptionalInt.empty(), Optional.of("loader"), Optional.empty(), Optional.empty(),
                NodeOptions.defaults()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("HTTP Basic needs both a user and a password; give them with basicAuth(user, password)");
        assertThatThrownBy(() -> new SinkApi("/events", "POST", Map.of(), Optional.empty(), Optional.empty(),
                OptionalInt.empty(), Optional.empty(), Optional.of("secret"), Optional.empty(),
                NodeOptions.defaults()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("HTTP Basic needs both a user and a password; give them with basicAuth(user, password)");
    }

    @Test
    void takesABodyWithTheRowsAnywhereAsAValueOfTheirOwn() {
        Pipeline p = Pipeline.builder("Push").build();
        Map<String, Object> deep = new LinkedHashMap<>();
        deep.put("note", null);
        deep.put("batch", List.of(Map.of("rows", "{{rows}}")));

        p.sinkApi("Whole", SinkApi.options().url("/events").body("{{rows}}"));
        p.sinkApi("Deep", SinkApi.options().url("/events").body(Map.of("source", "brokoli", "data", deep)));

        JsonNode ir = JSON.readTree(p.toJson());
        assertThat(ir.path("nodes").get(0).path("config").path("body_template").stringValue()).isEqualTo("{{rows}}");
        assertThat(ir.path("nodes").get(1).path("config").path("body_template")).isEqualTo(JSON.readTree("""
                {"source":"brokoli","data":{"note":null,"batch":[{"rows":"{{rows}}"}]}}"""));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesABodyWithoutTheRowsAsTheServerDoesAndLeavesThePipelineAsItWas() {
        Pipeline p = Pipeline.builder("Push").build();
        String before = p.toJson();

        for (Object body : List.of(Map.of("source", "brokoli"), Map.of("{{rows}}", "data"), "rows: {{rows}}",
                List.of("{{ rows }}"), 42, Map.of("data", Map.of("rows", "{{ROWS}}")))) {
            assertThatThrownBy(() -> p.sinkApi("Push", SinkApi.options().url("/events").body(body)))
                    .isInstanceOf(PipelineException.class)
                    .hasMessage("sink_api Push: body has no value \"{{rows}}\" for the rows of each batch, and the"
                            + " server refuses a body that would send none of them");
        }
        assertThat(p.toJson()).isEqualTo(before);
    }

    @Test
    void refusesABodyWithAValueThatHasNoJsonForm() {
        Pipeline p = Pipeline.builder("Push").build();
        SinkApi options = SinkApi.options().url("/events").body(Map.of("rows", "{{rows}}", "at", LocalDate.EPOCH));

        assertThatThrownBy(() -> p.sinkApi("Push", options))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("sink_api Push: body.at is a java.time.LocalDate; a JSON value is");
        assertThatThrownBy(() -> SinkApi.options().body(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("body");
        assertThatThrownBy(() -> new SinkApi("/events", "POST", Map.of(), null, Optional.empty(),
                OptionalInt.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NodeOptions.defaults()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("body");
    }

    private static JsonNode config(Pipeline p) {
        return JSON.readTree(p.toJson()).path("nodes").get(0).path("config");
    }
}
