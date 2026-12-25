package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ApplyPipelinesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final Pipeline p = Pipeline.builder("Shops").build();
    private final DatasetRef definitions = p.sourceFile("Definitions",
            SourceFile.options().path("/data/pipelines.json").format("json"));

    @Test
    void writesOnlyThatAPersonReviewsUnlessToldOtherwiseAsThePythonSdkDoes() {
        DatasetRef applied = p.applyPipelines("Apply", definitions, ApplyPipelines.options());

        JsonNode node = JSON.readTree(p.toJson()).path("nodes").get(1);
        assertThat(applied.nodeId()).isEqualTo("apply_1");
        assertThat(node.path("type").stringValue()).isEqualTo("apply_pipelines");
        assertThat(node.path("capabilities").toString()).isEqualTo("""
                ["compute","dataset-output"]""");
        assertThat(node.path("config").toString()).isEqualTo("""
                {"apply":"review"}""");
        assertThat(JSON.readTree(p.toJson()).path("edges").toString()).isEqualTo("""
                [{"from":"definitions_1","to":"apply_1"}]""");
        assertThat(p.validate()).isEmpty();
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void writesTheOptionsInThePythonSdksOrderWhateverTheOrderTheyAreSetIn() {
        p.applyPipelines("Apply", definitions, ApplyPipelines.options().nodeKey("sync").runOnInputChange(false)
                .allowEmpty(true).maxNodes(500).maxPipelines(1000).apply(ApplyMode.AUTO));

        JsonNode node = JSON.readTree(p.toJson()).path("nodes").get(1);
        assertThat(node.path("id").stringValue()).isEqualTo("sync");
        assertThat(node.path("config").toString()).isEqualTo("""
                {"apply":"auto","max_pipelines":1000,"max_nodes":500,"allow_empty":true,"run_on_input_change":false}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void letsAnotherNodeReadWhatWasDone() {
        DatasetRef applied = p.applyPipelines("Apply", definitions, ApplyPipelines.options());

        applied.then(p.notify("Tell", Notify.webhook("https://hooks.example.com/tell")));

        assertThat(JSON.readTree(p.toJson()).path("edges")).hasSize(2);
        assertThat(p.validate()).isEmpty();
    }

    @Test
    void refusesALimitTheServerRefuses() {
        ApplyPipelines options = ApplyPipelines.options();

        for (int count : new int[] {0, -1, 1001}) {
            assertThatThrownBy(() -> options.maxPipelines(count))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("max pipelines " + count + " is not from 1 to 1000, which the server takes");
        }
        for (int count : new int[] {0, -1, 501}) {
            assertThatThrownBy(() -> options.maxNodes(count))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("max nodes " + count + " is not from 1 to 500, which the server takes");
        }
        assertThat(options.maxPipelines(1).maxNodes(1)).isEqualTo(new ApplyPipelines(ApplyMode.REVIEW,
                OptionalInt.of(1), OptionalInt.of(1), Optional.empty(), Optional.empty(), Optional.empty()));
    }

    @Test
    void refusesANodeKeyTheServerRefusesAndANullValue() {
        assertThatThrownBy(() -> ApplyPipelines.options().nodeKey("Apply"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("node key Apply does not match [a-z][a-z0-9_-]{0,63}");
        assertThatThrownBy(() -> ApplyPipelines.options().nodeKey(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("nodeKey");
        assertThatThrownBy(() -> ApplyPipelines.options().apply(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("apply");
        assertThatThrownBy(() -> p.applyPipelines("Apply", null, ApplyPipelines.options()))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("input");
    }

    @Test
    void refusesASecondOneAndLeavesThePipelineAsItWas() {
        p.applyPipelines("Apply", definitions, ApplyPipelines.options());
        String before = p.toJson();

        assertThatThrownBy(() -> p.applyPipelines("Again", definitions, ApplyPipelines.options()))
                .isInstanceOf(PipelineException.class)
                .hasMessage("apply_pipelines Again: pipeline Shops already has the apply_pipelines apply_1, and the"
                        + " server refuses a second, because each would retire the pipelines the other made");
        assertThat(p.toJson()).isEqualTo(before);
    }

    @Test
    void refusesOneInAGroupAndLeavesThePipelineAsItWas() {
        String before = p.toJson();

        assertThatThrownBy(() -> p.group("Per shop", Group.options(NodeMap.over(definitions)),
                g -> g.applyPipelines("Apply", g.code("Read", Code.python("output_data = rows")),
                        ApplyPipelines.options())))
                .isInstanceOf(PipelineException.class)
                .hasMessage("apply_pipelines Apply: it is in group per_shop_1, which the server refuses because the"
                        + " node applies every pipeline its input defines at once; add it outside the group");
        assertThat(p.toJson()).isEqualTo(before);
        assertThat(p.applyPipelines("Apply", definitions, ApplyPipelines.options()).nodeId()).isEqualTo("apply_1");
    }

    @Test
    void refusesASecondInputAndTakesTheSameOneTwice() {
        DatasetRef others = p.sourceFile("Others", SourceFile.options().path("/data/others.json").format("json"));
        ConditionRef gate = p.conditionNode("Any", others, Condition.options().expression("row_count > 0"));
        DatasetRef applied = p.applyPipelines("Apply", definitions, ApplyPipelines.options());
        String before = p.toJson();

        assertThatThrownBy(() -> others.then(applied))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the edge others_1 -> apply_1 is one too many: node apply_1 (type apply_pipelines) takes"
                        + " exactly 1 input, and it already has definitions_1");
        assertThatThrownBy(() -> gate.when(applied))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("condition branch target apply_1 already has an input from definitions_1");
        definitions.then(applied);
        assertThat(p.toJson()).isEqualTo(before);
    }
}
