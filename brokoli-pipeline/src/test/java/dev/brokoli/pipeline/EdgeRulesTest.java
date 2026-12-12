package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EdgeRulesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void refusesAnEdgeOutOfASinkANotifyOrAMigrateAsTheServerDoes() {
        Pipeline p = Pipeline.builder("Edges").build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/in.csv"));
        Map<NodeRef, String> ends = new LinkedHashMap<>();
        ends.put(p.sinkFile("Save", rows, SinkFile.options().path("/out.csv")), "sink_file");
        ends.put(p.sinkDb("Load", rows, SinkDb.options().table("orders")), "sink_db");
        ends.put(p.sinkApi("Push", rows, SinkApi.options().url("/push")), "sink_api");
        ends.put(p.notify("Tell", rows, Notify.webhook("https://hooks.example.com/tell")), "notify");
        ends.put(p.migrate("Copy", Migrate.options()), "migrate");
        DatasetRef clean = p.transform("Clean", Transform.options());

        ends.forEach((end, type) -> assertThatThrownBy(() -> end.then(clean))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge " + end.nodeId() + " -> clean_1: node " + end.nodeId()
                        + " (type " + type + ") cannot have outgoing edges"));
        assertThat(JSON.readTree(p.toJson()).path("edges")).hasSize(4);
    }

    @Test
    void refusesAnEdgeIntoASourceADbtOrAMigrateAsTheServerDoes() {
        Pipeline p = Pipeline.builder("Edges").build();
        DatasetRef ready = p.wait("Ready", Wait.fileExists("/in/*.csv"));
        Map<NodeRef, String> starts = new LinkedHashMap<>();
        starts.put(p.sourceFile("Read", SourceFile.options().path("/in.csv")), "source_file");
        starts.put(p.sourceDb("Query", SourceDb.options().query("SELECT 1")), "source_db");
        starts.put(p.sourceApi("Fetch", SourceApi.options().url("/items")), "source_api");
        starts.put(p.dbt("Models", Dbt.options()), "dbt");
        starts.put(p.migrate("Copy", Migrate.options()), "migrate");
        ConditionRef gate = p.conditionNode("Gate", ready, Condition.options().expression("row_count > 0"));

        starts.forEach((start, type) -> {
            String refused = ": node " + start.nodeId() + " (type " + type + ") cannot receive incoming edges";
            assertThatThrownBy(() -> ready.then(start))
                    .isInstanceOf(PipelineException.class)
                    .hasMessage("the server refuses the edge ready_1 -> " + start.nodeId() + refused);
            assertThatThrownBy(() -> gate.when(start))
                    .isInstanceOf(PipelineException.class)
                    .hasMessage("the server refuses the edge gate_1 -> " + start.nodeId() + refused);
        });
        assertThat(JSON.readTree(p.toJson()).path("edges").toString()).isEqualTo("""
                [{"from":"ready_1","to":"gate_1"}]""");
    }

    @Test
    void refusesTheEdgeOutOfTheSinkFirstAsTheServerListsIt() {
        Pipeline p = Pipeline.builder("Edges").build();
        NodeRef load = p.sinkDb("Load", SinkDb.options().table("orders"));

        assertThatThrownBy(() -> load.then(p.sourceDb("Query", SourceDb.options().query("SELECT 1"))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge load_1 -> query_1: node load_1 (type sink_db) cannot have"
                        + " outgoing edges");
    }

    @Test
    void refusesAnInputTheServerRefusesAnEdgeFromAndLeavesThePipelineAsItWas() {
        Pipeline p = Pipeline.builder("Edges").build();
        NodeRef load = p.sinkDb("Load", SinkDb.options().table("orders"));
        DatasetRef users = p.sourceDb("Users", SourceDb.options().query("SELECT 1"));
        String before = p.toJson();

        assertThatThrownBy(() -> p.transform("Shape", load, Transform.options()))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge load_1 -> shape_1: node load_1 (type sink_db) cannot have"
                        + " outgoing edges");
        assertThatThrownBy(() -> p.join("Enrich", users, load, Join.options().on("id")))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge load_1 -> enrich_1: node load_1 (type sink_db) cannot have"
                        + " outgoing edges");
        assertThat(p.toJson()).isEqualTo(before);
        assertThat(p.transform("Shape", Transform.options()).nodeId()).isEqualTo("shape_1");
        assertThat(JSON.readTree(p.toJson()).path("edges")).isEmpty();
    }

    @Test
    void drawsTheEdgesTheServerTakes() {
        Pipeline p = Pipeline.builder("Edges").build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/in.csv"));
        DatasetRef ready = p.wait("Ready", rows, Wait.fileExists("/in/*.csv"));
        ready.then(p.transform("Clean", Transform.options())).then(p.sinkFile("Save", SinkFile.options()
                .path("/out.csv")));
        p.dbt("Models", Dbt.options()).then(p.notify("Done", Notify.webhook("https://hooks.example.com/done")));
        p.migrate("Copy", Migrate.options().sourceConnId("oltp").targetConnId("dwh").query("SELECT 1").table("t"));

        assertThat(JSON.readTree(p.toJson()).path("edges").toString()).isEqualTo("""
                [{"from":"read_1","to":"ready_1"},{"from":"ready_1","to":"clean_1"},{"from":"clean_1","to":"save_1"},\
                {"from":"models_1","to":"done_1"}]""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }
}
