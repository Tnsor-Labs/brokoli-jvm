package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;
import java.util.stream.StreamSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConditionRefTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Condition ANY_ROWS = Condition.options().expression("row_count > 0");

    @Test
    void writesTheExpressionAndEachBranchAsATrueOrFalseEdgeAtIrTwoPointOne() {
        Pipeline p = Pipeline.builder("Guarded").build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/in.csv"));
        ConditionRef gate = p.conditionNode("Any Rows", rows, ANY_ROWS);

        NodeRef load = gate.when(p.sinkFile("Load", SinkFile.options().path("/out.csv")));
        NodeRef alert = gate.otherwise(p.notify("Alert", Notify.webhook("https://hooks.example/x")));

        JsonNode ir = JSON.readTree(p.toJson());
        assertThat(gate.nodeId()).isEqualTo("any_rows_1");
        assertThat(load.nodeId()).isEqualTo("load_1");
        assertThat(alert.nodeId()).isEqualTo("alert_1");
        assertThat(ir.path("ir_version").stringValue()).isEqualTo("2.1");
        assertThat(node(ir, "any_rows_1").toString()).isEqualTo("""
                {"id":"any_rows_1","type":"condition","name":"Any Rows","config":{"expression":"row_count > 0"},\
                "capabilities":["compute"]}""");
        assertThat(ir.path("edges").toString()).isEqualTo("""
                [{"from":"read_1","to":"any_rows_1"},{"from":"any_rows_1","to":"load_1","condition":true},\
                {"from":"any_rows_1","to":"alert_1","condition":false}]""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void takesItsInputFromThenAndItsIdFromTheNodeKey() {
        Pipeline p = Pipeline.builder("Guarded").build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/in.csv"));
        ConditionRef gate = rows.then(p.conditionNode("Any Rows", ANY_ROWS.nodeKey("gate")));

        gate.when(p.sinkFile("Load", SinkFile.options().path("/out.csv")));

        assertThat(gate.nodeId()).isEqualTo("gate");
        assertThat(JSON.readTree(p.toJson()).path("edges").toString()).isEqualTo("""
                [{"from":"read_1","to":"gate"},{"from":"gate","to":"load_1","condition":true}]""");
    }

    @Test
    void writesIrTwoPointZeroAndPlainEdgesForAConditionThatRoutesNoBranchAsThePythonSdkDoes() {
        Pipeline p = Pipeline.builder("Guarded").build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/in.csv"));
        ConditionRef gate = p.conditionNode("Any Rows", rows, Condition.options());

        gate.then(p.sinkFile("Load", SinkFile.options().path("/out.csv")));

        JsonNode ir = JSON.readTree(p.toJson());
        assertThat(ir.path("ir_version").stringValue()).isEqualTo("2.0");
        assertThat(ir.path("edges").get(1).toString()).isEqualTo("""
                {"from":"any_rows_1","to":"load_1"}""");
    }

    @Test
    void drawsTheSameBranchTwiceOnce() {
        Pipeline p = Pipeline.builder("Guarded").build();
        ConditionRef gate = p.conditionNode("Any Rows", p.sourceFile("Read", SourceFile.options().path("/in.csv")),
                ANY_ROWS);
        NodeRef load = p.sinkFile("Load", SinkFile.options().path("/out.csv"));

        gate.when(load);
        gate.when(load);

        assertThat(JSON.readTree(p.toJson()).path("edges")).hasSize(2);
    }

    @Test
    void refusesABranchFromAConditionWithoutExactlyOneInput() {
        Pipeline p = Pipeline.builder("Guarded").build();
        DatasetRef a = p.sourceFile("Read A", SourceFile.options().path("/a.csv"));
        DatasetRef b = p.sourceFile("Read B", SourceFile.options().path("/b.csv"));
        ConditionRef alone = p.conditionNode("Alone", ANY_ROWS);
        ConditionRef twice = p.conditionNode("Twice", a, ANY_ROWS);
        b.then(twice);

        assertThatThrownBy(() -> alone.when(p.sinkFile("Load", SinkFile.options().path("/out.csv"))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("condition alone_1 must have exactly one input to route branches, not 0");
        assertThatThrownBy(() -> twice.when(p.sinkFile("Load", SinkFile.options().path("/out.csv"))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("condition twice_1 must have exactly one input to route branches, not 2");
    }

    @Test
    void refusesASecondInputOnceTheConditionRoutesABranch() {
        Pipeline p = Pipeline.builder("Guarded").build();
        DatasetRef a = p.sourceFile("Read A", SourceFile.options().path("/a.csv"));
        DatasetRef b = p.sourceFile("Read B", SourceFile.options().path("/b.csv"));
        ConditionRef gate = p.conditionNode("Any Rows", a, ANY_ROWS);
        gate.when(p.sinkFile("Load", SinkFile.options().path("/out.csv")));

        assertThatThrownBy(() -> b.then(gate))
                .isInstanceOf(PipelineException.class)
                .hasMessage("condition any_rows_1 must have exactly one input to route branches, not 2");
        assertThat(JSON.readTree(p.toJson()).path("edges")).hasSize(2);
    }

    @Test
    void refusesABranchFromAConditionWithABlankExpressionAndAcceptsOneWithSpacesAround() {
        for (String blank : List.of("", " \t\n", "\u00a0", "\u0085", "\u2007", "\u3000")) {
            Pipeline p = Pipeline.builder("Guarded").build();
            ConditionRef gate = p.conditionNode("Any Rows", p.sourceFile("Read", SourceFile.options().path("/in.csv")),
                    Condition.options().expression(blank));

            assertThatThrownBy(() -> gate.when(p.sinkFile("Load", SinkFile.options().path("/out.csv"))))
                    .isInstanceOf(PipelineException.class)
                    .hasMessage("condition any_rows_1 has no expression to route its branches by");
        }
        Pipeline p = Pipeline.builder("Guarded").build();
        ConditionRef gate = p.conditionNode("Any Rows", p.sourceFile("Read", SourceFile.options().path("/in.csv")),
                Condition.options().expression(" row_count > 0 "));

        assertThat(gate.when(p.sinkFile("Load", SinkFile.options().path("/out.csv"))).nodeId()).isEqualTo("load_1");
    }

    @Test
    void refusesAPlainEdgeFromAConditionThatRoutesBranchesInEitherOrder() {
        Pipeline p = Pipeline.builder("Guarded").build();
        ConditionRef gate = p.conditionNode("Any Rows", p.sourceFile("Read", SourceFile.options().path("/in.csv")),
                ANY_ROWS);
        gate.when(p.sinkFile("Load", SinkFile.options().path("/out.csv")));
        NodeRef audit = p.sinkFile("Audit", SinkFile.options().path("/audit.csv"));

        assertThatThrownBy(() -> gate.then(audit))
                .isInstanceOf(PipelineException.class)
                .hasMessage("condition any_rows_1 routes branches, so its edge to audit_1 must be drawn with when() or"
                        + " otherwise()");
        assertThatThrownBy(() -> p.transform("Shape", gate, Transform.options()))
                .isInstanceOf(PipelineException.class)
                .hasMessage("condition any_rows_1 routes branches, so its edge to shape_1 must be drawn with when() or"
                        + " otherwise()");

        Pipeline q = Pipeline.builder("Guarded").build();
        ConditionRef plain = q.conditionNode("Any Rows", q.sourceFile("Read", SourceFile.options().path("/in.csv")),
                ANY_ROWS);
        plain.then(q.sinkFile("Audit", SinkFile.options().path("/audit.csv")));

        assertThatThrownBy(() -> plain.when(q.sinkFile("Load", SinkFile.options().path("/out.csv"))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("condition any_rows_1 routes branches, so its edge to audit_1 must be drawn with when() or"
                        + " otherwise()");
    }

    @Test
    void refusesATargetOnBothBranchesOrOnABranchAndAPlainEdge() {
        Pipeline p = Pipeline.builder("Guarded").build();
        ConditionRef gate = p.conditionNode("Any Rows", p.sourceFile("Read", SourceFile.options().path("/in.csv")),
                ANY_ROWS);
        NodeRef load = gate.when(p.sinkFile("Load", SinkFile.options().path("/out.csv")));

        assertThatThrownBy(() -> gate.otherwise(load))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the edge any_rows_1 -> load_1 cannot belong to more than one branch");
        assertThatThrownBy(() -> gate.then(load))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the edge any_rows_1 -> load_1 cannot belong to more than one branch");
    }

    @Test
    void refusesAConditionAsTheTargetOfABranch() {
        Pipeline p = Pipeline.builder("Guarded").build();
        ConditionRef gate = p.conditionNode("Any Rows", p.sourceFile("Read", SourceFile.options().path("/in.csv")),
                ANY_ROWS);
        ConditionRef inner = p.conditionNode("Inner", ANY_ROWS);

        assertThatThrownBy(() -> gate.when(inner))
                .isInstanceOf(PipelineException.class)
                .hasMessage("nested conditional routing is not supported: route the branch of condition any_rows_1 to"
                        + " a node that is not a condition, not to condition inner_1");
    }

    @Test
    void refusesATargetThatAlreadyHasAnInputSuchAsTheLastNodeOfAThenChain() {
        Pipeline p = Pipeline.builder("Guarded").build();
        ConditionRef gate = p.conditionNode("Any Rows", p.sourceFile("Read", SourceFile.options().path("/in.csv")),
                ANY_ROWS);
        DatasetRef shaped = p.transform("Shape", Transform.options());

        assertThatThrownBy(() -> gate.when(shaped.then(p.sinkFile("Load", SinkFile.options().path("/out.csv")))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("condition branch target load_1 already has an input from shape_1; then() returns its"
                        + " target, so a then() chain given to when() or otherwise() routes the branch to the chain's"
                        + " last node and leaves its first node with no input. Route the branch to the first node and"
                        + " chain from it: gate.when(shaped); shaped.then(sink)");
    }

    @Test
    void refusesAConditionDownstreamOfAConditionThatRoutesBranches() {
        Pipeline p = Pipeline.builder("Guarded").build();
        ConditionRef outer = p.conditionNode("Outer", p.sourceFile("Read", SourceFile.options().path("/in.csv")),
                ANY_ROWS);
        DatasetRef shaped = outer.when(p.transform("Shape", Transform.options()));

        assertThatThrownBy(() -> p.conditionNode("Inner", shaped, ANY_ROWS))
                .isInstanceOf(PipelineException.class)
                .hasMessage("nested conditional routing is not supported: condition inner_1 is downstream of"
                        + " condition outer_1");
        ConditionRef inner = p.conditionNode("Inner", ANY_ROWS);
        assertThat(inner.nodeId()).isEqualTo("inner_1");
        assertThatThrownBy(() -> shaped.then(inner))
                .isInstanceOf(PipelineException.class)
                .hasMessage("nested conditional routing is not supported: condition inner_1 is downstream of"
                        + " condition outer_1");
        assertThat(JSON.readTree(p.toJson()).path("edges")).hasSize(2);
    }

    @Test
    void refusesABranchFromAConditionDownstreamOfAnotherCondition() {
        Pipeline p = Pipeline.builder("Guarded").build();
        ConditionRef outer = p.conditionNode("Outer", p.sourceFile("Read", SourceFile.options().path("/in.csv")),
                ANY_ROWS);
        ConditionRef inner = outer.then(p.transform("Shape", Transform.options()))
                .then(p.conditionNode("Inner", ANY_ROWS));

        assertThatThrownBy(() -> inner.when(p.sinkFile("Load", SinkFile.options().path("/out.csv"))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("nested conditional routing is not supported: condition inner_1 is downstream of"
                        + " condition outer_1");
    }

    @Test
    void refusesABranchTargetOfAnotherPipeline() {
        Pipeline p = Pipeline.builder("Guarded").build();
        ConditionRef gate = p.conditionNode("Any Rows", p.sourceFile("Read", SourceFile.options().path("/in.csv")),
                ANY_ROWS);
        NodeRef foreign = Pipeline.builder("Other").build().sinkFile("Load", SinkFile.options().path("/out.csv"));

        assertThatThrownBy(() -> gate.when(foreign))
                .isInstanceOf(PipelineException.class)
                .hasMessage("nodes from different pipelines cannot be connected: load_1 is not a node of pipeline"
                        + " Guarded");
    }

    private static JsonNode node(JsonNode ir, String nodeId) {
        return StreamSupport.stream(ir.path("nodes").spliterator(), false)
                .filter(node -> node.path("id").stringValue().equals(nodeId))
                .findFirst()
                .orElseThrow();
    }
}
