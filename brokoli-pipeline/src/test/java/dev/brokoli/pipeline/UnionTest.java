package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class UnionTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesTheUnionModeWithAnEdgeFromEachInputInOrder() {
        Pipeline p = Pipeline.builder("Pages").build();
        DatasetRef a = p.sourceFile("Read A", SourceFile.options().path("/a.csv"));
        DatasetRef b = p.sourceFile("Read B", SourceFile.options().path("/b.csv"));
        DatasetRef c = p.sourceFile("Read C", SourceFile.options().path("/c.csv"));

        DatasetRef merged = p.union("Merge", c, a, b);

        JsonNode ir = JSON.readTree(p.toJson());
        assertThat(merged.nodeId()).isEqualTo("merge_1");
        assertThat(ir.path("ir_version").stringValue()).isEqualTo("2.0");
        assertThat(ir.path("nodes").get(3).toString()).isEqualTo("""
                {"id":"merge_1","type":"union","name":"Merge","config":{"mode":"union"},\
                "capabilities":["compute","dataset-output"]}""");
        assertThat(ir.path("edges").toString()).isEqualTo("""
                [{"from":"read_c_1","to":"merge_1"},{"from":"read_a_1","to":"merge_1"},\
                {"from":"read_b_1","to":"merge_1"}]""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void takesItsIdFromTheNodeKey() {
        Pipeline p = Pipeline.builder("Pages").build();
        DatasetRef a = p.sourceFile("Read A", SourceFile.options().path("/a.csv"));
        DatasetRef b = p.sourceFile("Read B", SourceFile.options().path("/b.csv"));

        assertThat(p.union("Merge", Union.options().nodeKey("all"), a, b).nodeId()).isEqualTo("all");
    }

    @Test
    void drawsAnInputGivenTwiceOnceAsThePythonSdkDoes() {
        Pipeline p = Pipeline.builder("Pages").build();
        DatasetRef a = p.sourceFile("Read A", SourceFile.options().path("/a.csv"));
        DatasetRef b = p.sourceFile("Read B", SourceFile.options().path("/b.csv"));

        p.union("Merge", a, b, a);

        assertThat(JSON.readTree(p.toJson()).path("edges").toString()).isEqualTo("""
                [{"from":"read_a_1","to":"merge_1"},{"from":"read_b_1","to":"merge_1"}]""");
    }

    @Test
    void refusesFewerThanTwoDifferentInputsWhichCoreRefuses() {
        Pipeline p = Pipeline.builder("Pages").build();
        DatasetRef a = p.sourceFile("Read A", SourceFile.options().path("/a.csv"));

        assertThatThrownBy(() -> p.union("Merge", a, a))
                .isInstanceOf(PipelineException.class)
                .hasMessage("union Merge reads only read_a_1; core runs a union of at least two different inputs");
        assertThatThrownBy(() -> p.union("Merge", a, a, a))
                .isInstanceOf(PipelineException.class)
                .hasMessage("union Merge reads only read_a_1; core runs a union of at least two different inputs");
        assertThat(JSON.readTree(p.toJson()).path("nodes")).hasSize(1);
    }

    @Test
    void refusesAnInputOfAnotherPipeline() {
        Pipeline p = Pipeline.builder("Pages").build();
        DatasetRef a = p.sourceFile("Read A", SourceFile.options().path("/a.csv"));
        DatasetRef foreign = Pipeline.builder("Other").build()
                .sourceFile("Read A", SourceFile.options().path("/a.csv"));

        assertThatThrownBy(() -> p.union("Merge", a, foreign))
                .isInstanceOf(PipelineException.class)
                .hasMessage("nodes from different pipelines cannot be connected: read_a_1 is not a node of pipeline"
                        + " Pages");
    }

    @Test
    void refusesAConditionThatRoutesBranchesAsAnInputAndKeepsTheIdFree() {
        Pipeline p = Pipeline.builder("Pages").build();
        DatasetRef a = p.sourceFile("Read A", SourceFile.options().path("/a.csv"));
        ConditionRef gate = p.conditionNode("Any Rows", a, Condition.options().expression("row_count > 0"));
        DatasetRef kept = gate.when(p.transform("Keep", Transform.options()));

        assertThatThrownBy(() -> p.union("Merge", kept, gate))
                .isInstanceOf(PipelineException.class)
                .hasMessage("condition any_rows_1 routes branches, so its edge to merge_1 must be drawn with when() or"
                        + " otherwise()");
        assertThat(p.union("Merge", a, kept).nodeId()).isEqualTo("merge_1");
    }
}
