package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PluginTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Plugin ORDERS = Plugin.source("source_acme", "orders");
    private static final Plugin CLEAN = Plugin.transform("acme_clean");
    private static final Plugin SAVE = Plugin.sink("sink_acme", "copy");

    private final Pipeline p = Pipeline.builder("Shop").build();

    @Test
    void writesTheCapabilitiesOfItsKindAndTheStreamWithTheSettings() {
        DatasetRef orders = p.plugin("Orders", ORDERS.config(Map.of("region", "emea")));
        DatasetRef clean = p.plugin("Clean", orders, CLEAN.nodeKey("clean"));
        p.plugin("Save", clean, SAVE);

        assertThat(JSON.readTree(p.toJson()).path("nodes").toString()).isEqualTo("""
                [{"id":"orders_1","type":"source_acme","name":"Orders",\
                "config":{"region":"emea","stream":"orders"},"capabilities":["source","dataset-output"]},\
                {"id":"clean","type":"acme_clean","name":"Clean","config":{},\
                "capabilities":["compute","dataset-output"]},\
                {"id":"save_1","type":"sink_acme","name":"Save","config":{"stream":"copy"},"capabilities":["sink"]}]""");
        assertThat(p.validate()).isEmpty();
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void goesByTheKindAndNotByTheStartOfTheType() {
        DatasetRef events = p.plugin("Events", Plugin.source("acme_events", "events"));
        DatasetRef clean = p.plugin("Clean", Plugin.transform("source_clean"));

        events.then(clean);

        assertThat(p.validate()).isEmpty();
        assertThatThrownBy(() -> clean.then(events))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge clean_1 -> events_1: node events_1 (type acme_events) cannot"
                        + " receive incoming edges");
        assertThatThrownBy(() -> p.plugin("More", clean, Plugin.source("acme_events", "events")))
                .isInstanceOf(PipelineException.class)
                .hasMessageContaining("node more_1 (type acme_events) cannot receive incoming edges");
        ConditionRef gate = p.conditionNode("Gate", clean, Condition.options().expression("row_count > 0"));
        assertThatThrownBy(() -> gate.when(events))
                .isInstanceOf(PipelineException.class)
                .hasMessageContaining("node events_1 (type acme_events) cannot receive incoming edges");
    }

    @Test
    void takesAnEdgeOutOfASinkAsTheServerDoes() {
        DatasetRef saved = p.plugin("Save", p.plugin("Orders", ORDERS), SAVE);

        p.sinkFile("Copy", saved, SinkFile.options().path("/out.csv"));

        assertThat(p.validate()).isEmpty();
    }

    @Test
    void startsAPipelineOnlyAsASource() {
        p.plugin("Save", SAVE);
        assertThat(p.validate()).singleElement().asString().contains("has no node to start with");

        Pipeline source = Pipeline.builder("Source").build();
        source.plugin("Orders", ORDERS);
        assertThat(source.validate()).isEmpty();
    }

    @Test
    void startsAPipelineWithAnActionAndTakesAnInputForOne() {
        Plugin refresh = Plugin.action("acme_refresh").config(Map.of("conn_id", "acme"));
        DatasetRef first = p.plugin("Refresh", refresh);
        assertThat(p.validate()).isEmpty();

        p.plugin("Refresh", first, refresh);

        assertThat(JSON.readTree(p.toJson()).path("nodes").get(1).toString()).isEqualTo("""
                {"id":"refresh_2","type":"acme_refresh","name":"Refresh","config":{"conn_id":"acme"},\
                "capabilities":["compute","dataset-output"]}""");
        assertThat(p.validate()).isEmpty();
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void doesNotStartAPipelineWithAnActionThatNeedsTheOutputOfATransform() {
        p.plugin("Clean", CLEAN).then(p.plugin("Refresh", Plugin.action("acme_refresh")));

        assertThat(p.validate()).singleElement().asString().contains("has no node to start with");
    }

    @Test
    void writesTheStreamInPlaceOfASettingWithItsName() {
        p.plugin("Orders", ORDERS.config(Map.of("stream", "other")));
        p.plugin("Clean", CLEAN.config(Map.of("stream", "other")));

        JsonNode nodes = JSON.readTree(p.toJson()).path("nodes");
        assertThat(nodes.get(0).path("config").toString()).isEqualTo("""
                {"stream":"orders"}""");
        assertThat(nodes.get(1).path("config").toString()).isEqualTo("""
                {"stream":"other"}""");
    }

    @Test
    void keepsItsOwnCopyOfTheSettingsAndTakesANullValue() {
        Map<String, Object> settings = new HashMap<>(Map.of("region", "emea"));
        settings.put("limit", null);
        Plugin plugin = CLEAN.config(settings);
        settings.put("region", "apac");

        assertThat(plugin.config()).containsEntry("region", "emea").containsEntry("limit", null).hasSize(2);
        assertThat(plugin.config(Map.of("strict", true)).config()).isEqualTo(Map.of("strict", true));
    }

    @Test
    void refusesASettingWithNoJsonFormAndAddsNoNode() {
        assertThatThrownBy(() -> p.plugin("Clean", CLEAN.config(Map.of("days", Arrays.asList(1, Double.NaN)))))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("acme_clean Clean: config.days[1] is NaN; a JSON value is");
        assertThat(JSON.readTree(p.toJson()).path("nodes")).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"source_file", "source_api", "source_db", "transform", "project", "aggregate", "filter",
            "quality_check", "contract_gate", "sql_generate", "code", "task", "join", "sink_file", "sink_db", "sink_api",
            "migrate", "condition", "dbt", "notify", "bash", "union", "dataset_map", "dataset_filter", "wait", "group",
            "call", "apply_pipelines"})
    void refusesATypeThatIsBrokolis(String type) {
        for (Runnable node : List.<Runnable>of(() -> Plugin.source(type, "orders"), () -> Plugin.sink(type, "orders"),
                () -> Plugin.transform(type), () -> Plugin.action(type))) {
            assertThatThrownBy(node::run)
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage(type + " is a node type of Brokoli, not of a plugin");
        }
    }

    @Test
    void refusesANodeWithNoTypeOrAKeyThatIsNoIdAndASourceOrSinkWithNoStream() {
        assertThatThrownBy(() -> Plugin.transform(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a plugin node needs the node type that the plugin declares");
        assertThatThrownBy(() -> CLEAN.nodeKey("Clean Up"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Clean Up");
        for (PluginKind kind : List.of(PluginKind.SOURCE, PluginKind.SINK)) {
            for (Optional<String> stream : List.of(Optional.<String>empty(), Optional.of(""))) {
                assertThatThrownBy(() -> new Plugin(kind, "acme", stream, Map.of(), Optional.empty()))
                        .isInstanceOf(IllegalArgumentException.class)
                        .hasMessage("the plugin node acme needs the name of the plugin's stream that it reads or"
                                + " writes");
            }
        }
    }
}
