package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class CallTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Pipeline p = Pipeline.builder("Nightly").build();

    @Test
    void writesThePipelineAndTheTextOfItsParametersInTheOrderOfTheirNames() {
        DatasetRef orders = p.call("Orders", Call.pipeline("load-orders")
                .params(Map.of("full", true, "day", "${run.date}", "batch", 20261014)));

        JsonNode node = JSON.readTree(p.toJson()).path("nodes").get(0);
        assertThat(orders.nodeId()).isEqualTo("orders_1");
        assertThat(node.path("type").stringValue()).isEqualTo("call");
        assertThat(node.path("capabilities").toString()).isEqualTo("""
                ["source","dataset-output"]""");
        assertThat(node.path("config").toString()).isEqualTo("""
                {"pipeline_id":"load-orders","params":{"batch":"20261014","day":"${run.date}","full":"true"}}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void takesAPipelineByItsIdAndLeavesOutParametersThatAreNotSet() {
        p.call("Regions", Call.pipeline(Pipeline.builder("Load Regions").build()).nodeKey("regions"));

        JsonNode node = JSON.readTree(p.toJson()).path("nodes").get(0);
        assertThat(node.path("id").stringValue()).isEqualTo("regions");
        assertThat(node.path("config").toString()).isEqualTo("""
                {"pipeline_id":"load-regions"}""");
    }

    @Test
    void writesTheRetriesAfterTheParametersAsThePythonSdkDoes() {
        p.call("Orders", Call.pipeline("load-orders").retryDelay(Duration.ofSeconds(5)).retries(2)
                .params(Map.of("day", "monday")).nodeKey("orders"));
        p.call("Regions", Call.pipeline("load-regions").retries(0, Backoff.LINEAR));
        p.call("Shops", Call.pipeline("load-shops").retryDelay(Duration.ofMillis(250)));

        assertThat(JSON.readTree(p.toJson()).path("nodes")).map(node -> node.path("config").toString())
                .containsExactly("""
                        {"pipeline_id":"load-orders","params":{"day":"monday"},"max_retries":2,\
                        "retry_backoff":"exponential","retry_delay":5000}""", """
                        {"pipeline_id":"load-regions","max_retries":0,"retry_backoff":"linear"}""", """
                        {"pipeline_id":"load-shops","retry_delay":250}""");
        assertThat(JSON.readTree(p.toJson()).path("nodes").get(0).path("id").stringValue()).isEqualTo("orders");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesRetriesAndADelayThatTheServerCannotRead() {
        Call call = Call.pipeline("load-orders");

        assertThatThrownBy(() -> call.retries(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("retries -1 is negative");
        assertThatThrownBy(() -> call.retryDelay(Duration.ofNanos(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("is not a whole number of milliseconds");
        assertThatThrownBy(() -> call.retries(1, null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("retryBackoff");
        assertThatThrownBy(() -> call.retryDelay(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("retryDelay");
    }

    @Test
    void takesAnEdgeFromANodeAndFromABranchAsTheServerDoes() {
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/in.csv"));
        DatasetRef first = rows.then(p.call("First", Call.pipeline("first")));
        ConditionRef gate = p.conditionNode("Gate", first, Condition.options().expression("row_count > 0"));
        gate.when(p.call("Second", Call.pipeline("second")));

        assertThat(JSON.readTree(p.toJson()).path("edges").toString()).isEqualTo("""
                [{"from":"read_1","to":"first_1"},{"from":"first_1","to":"gate_1"},\
                {"from":"gate_1","to":"second_1","condition":true}]""");
        assertThat(p.validate()).isEmpty();
    }

    @Test
    void takesTheOutputOfMoreThanOneNodeOnlyForTheOrder() {
        DatasetRef first = p.call("First", Call.pipeline("first"));
        DatasetRef second = p.call("Second", Call.pipeline("second"));
        DatasetRef last = p.call("Last", Call.pipeline("last"));

        first.then(last);
        second.then(last);

        assertThat(JSON.readTree(p.toJson()).path("edges")).hasSize(2);
        assertThat(p.validate()).isEmpty();
    }

    @Test
    void isWrittenInAGroupAsBothSdksDo() {
        DatasetRef shops = p.sourceFile("Shops", SourceFile.options().path("/in.csv"));

        p.group("Each", Group.options(NodeMap.over(shops).key("id")), g -> {
            NodeRef start = g.code("Start", Code.python("output_data = rows"));
            start.then(g.call("Load", Call.pipeline("load-shop")));
        });

        assertThat(p.validate()).isEmpty();
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void keepsItsOwnCopyOfTheParametersAndReplacesThoseSetBefore() {
        Map<String, Object> params = new HashMap<>(Map.of("day", "monday"));
        Call call = Call.pipeline("load-orders").params(params);
        params.put("day", "tuesday");

        assertThat(call).isEqualTo(new Call("load-orders", Map.of("day", "monday"), Optional.empty(),
                OptionalInt.empty(), Backoff.EXPONENTIAL, Optional.empty()));
        assertThat(call.params(Map.of("full", false)).params()).isEqualTo(Map.of("full", "false"));
    }

    @Test
    void refusesACallWithNoPipelineAKeyThatIsNoIdAndAValueWithNoJsonForm() {
        assertThatThrownBy(() -> Call.pipeline(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a call needs the id of the pipeline to run");
        assertThatThrownBy(() -> Call.pipeline("load-orders").nodeKey("Load Orders"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Load Orders");
        assertThatThrownBy(() -> Call.pipeline("load-orders").params(Map.of("days", List.of(Double.NaN))))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("params.days[0] is NaN; a JSON value is");
    }
}
