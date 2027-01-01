package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PipelineValidateTest {

    private static final String NO_START = "pipeline Shop has no node to start with, such as a source, a dbt, a"
            + " migrate, a task with no input port, or a code, bash, wait, call or action of a plugin that no edge"
            + " leads to, and the server refuses a pipeline without one";
    private static final String NO_EDGE = " has no edge, and the server refuses a node with no edge in a pipeline of"
            + " more than one node, unless it is a migrate, a call, a bash, a dbt or an action of a plugin";

    @Test
    void reportsAPipelineWithNoNodeAsTheServerDoes() {
        Pipeline p = Pipeline.builder("Shop").build();

        assertThat(p.validate()).containsExactly(
                "pipeline Shop has no node, and the server refuses a pipeline without one");
    }

    @Test
    void reportsAPipelineWithNoNodeToStartWith() {
        Pipeline p = Pipeline.builder("Shop").build();
        NodeRef clean = p.transform("Clean", Transform.options());

        assertThat(p.validate()).containsExactly(NO_START);

        clean.then(p.code("Score", Code.python("output_data = rows")));
        assertThat(p.validate()).containsExactly(NO_START);

        p.dbt("Models", Dbt.options());
        assertThat(p.validate()).isEmpty();
    }

    @Test
    void takesAPipelineThatStartsWithACodeABashAWaitOrACall() {
        List<Function<Pipeline, NodeRef>> starts = List.of(
                p -> p.code("Start", Code.python("output_data = rows")),
                p -> p.bash("Start", Bash.options().command("echo ready")),
                p -> p.wait("Start", Wait.fileExists("/in/ready")),
                p -> p.call("Start", Call.pipeline("load-orders")));

        assertThat(starts).allSatisfy(start -> {
            Pipeline p = Pipeline.builder("Shop").build();
            NodeRef first = start.apply(p);
            assertThat(p.validate()).isEmpty();

            first.then(p.transform("Clean", Transform.options()));
            assertThat(p.validate()).isEmpty();
        });
    }

    @Test
    void reportsACallThatWaitsForANodeThatCannotStart() {
        Pipeline p = Pipeline.builder("Shop").build();
        p.transform("Clean", Transform.options()).then(p.call("Orders", Call.pipeline("load-orders")));

        assertThat(p.validate()).containsExactly(NO_START);
    }

    @Test
    void takesCallsWithNoEdgeBesideOtherNodes() {
        Pipeline p = Pipeline.builder("Shop").build();
        p.call("Orders", Call.pipeline("load-orders"));
        p.call("Shops", Call.pipeline("load-shops"));
        assertThat(p.validate()).isEmpty();

        p.code("Score", Code.python("output_data = rows"));
        assertThat(p.validate()).containsExactly("node score_1" + NO_EDGE);
    }

    @Test
    void takesABashADbtAndAnActionOfAPluginWithNoEdgeBesideOtherNodes() {
        List<Function<Pipeline, NodeRef>> steps = List.of(
                p -> p.bash("Step", Bash.options().command("vacuum.sh")),
                p -> p.dbt("Step", Dbt.options()),
                p -> p.plugin("Step", Plugin.action("acme_refresh")));

        assertThat(steps).allSatisfy(step -> {
            Pipeline p = Pipeline.builder("Shop").build();
            p.call("Orders", Call.pipeline("load-orders"));
            step.apply(p);
            assertThat(p.validate()).isEmpty();
        });
    }

    @Test
    void reportsEveryOtherNodeWithNoEdgeBesideOtherNodes() {
        List<Function<Pipeline, NodeRef>> steps = List.of(
                p -> p.code("Step", Code.python("output_data = rows")),
                p -> p.wait("Step", Wait.fileExists("/in/ready")),
                p -> p.transform("Step", Transform.options()),
                p -> p.sourceFile("Step", SourceFile.options().path("/in/rows.csv")),
                p -> p.sinkFile("Step", SinkFile.options().path("/out/rows.csv")),
                p -> p.plugin("Step", Plugin.source("source_acme", "orders")),
                p -> p.plugin("Step", Plugin.transform("acme_clean")),
                p -> p.plugin("Step", Plugin.sink("sink_acme", "orders")));

        assertThat(steps).allSatisfy(step -> {
            Pipeline p = Pipeline.builder("Shop").build();
            p.bash("Vacuum", Bash.options().command("vacuum.sh"));
            step.apply(p);
            assertThat(p.validate()).containsExactly("node step_1" + NO_EDGE);
        });
    }

    @Test
    void reportsEachNodeWithNoEdgeInAPipelineOfMoreThanOneNodeExceptAMigrate() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM orders").connId("shop"));
        orders.then(p.sinkFile("Write", SinkFile.options().path("/out/orders.csv")));
        p.code("Score", Code.python("output_data = rows"));
        p.sourceFile("Read", SourceFile.options().path("/in/rows.csv"));
        p.migrate("Copy", Migrate.options().sourceConnId("oltp").targetConnId("dwh").query("SELECT 1").table("t"));

        assertThat(p.validate()).containsExactly("node score_1" + NO_EDGE, "node read_1" + NO_EDGE);
        Pipeline one = Pipeline.builder("One").build();
        one.sourceFile("Read", SourceFile.options().path("/in/rows.csv"));
        assertThat(one.validate()).isEmpty();
    }

    @Test
    void reportsAConditionThatRoutesNoBranchOnlyInAnIrVersionWhoseServerRefusesIt() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM orders").connId("shop"));
        orders.then(p.conditionNode("Plain", Condition.options().expression("row_count > 0")))
                .then(p.sinkFile("Write", SinkFile.options().path("/out/orders.csv")));
        orders.then(p.conditionNode("Blank", Condition.options()));
        assertThat(p.validate()).isEmpty();

        p.conditionNode("Routes", orders, Condition.options().expression("row_count > 9"))
                .when(p.sinkFile("Many", SinkFile.options().path("/out/many.csv")));
        assertThat(p.validate()).containsExactly(noBranch("2.1"), noExpression("2.1"));

        eachOrder(p, orders);
        assertThat(p.validate()).containsExactly(noBranch("2.3"), noExpression("2.3"));
    }

    @Test
    void reportsAConditionWithNoInputInEveryIrVersion() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM orders").connId("shop"));
        orders.then(p.sinkFile("Write", SinkFile.options().path("/out/orders.csv")));
        ConditionRef gate = p.conditionNode("Gate", Condition.options().expression("row_count > 0"));
        gate.then(p.sinkFile("Log", SinkFile.options().path("/out/log.csv")));

        assertThat(p.validate()).containsExactly("node gate_1 has no input, and a condition takes exactly one");
        orders.then(gate);
        assertThat(p.validate()).isEmpty();
    }

    @Test
    void doesNotReportAConditionInAGroupAsTheServerDoesNot() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM orders").connId("shop"));
        p.group("Per order", Group.options(NodeMap.over(orders)), g -> g.conditionNode("Gate", Condition.options())
                .then(g.code("Load", Code.python("output_data = rows"))));

        assertThat(p.validate()).isEmpty();
    }

    private static void eachOrder(Pipeline p, DatasetRef orders) {
        p.group("Per order", Group.options(NodeMap.over(orders)),
                g -> g.code("Load", Code.python("output_data = rows")));
    }

    private static String noBranch(String irVersion) {
        return "the edge plain_1 -> write_1 leaves a condition and is no branch, and the server refuses that in a"
                + " pipeline of IR " + irVersion + "; draw it with when() or otherwise()";
    }

    private static String noExpression(String irVersion) {
        return "condition blank_1 has no expression, and the server refuses that in a pipeline of IR " + irVersion;
    }

    @Test
    void refusesAnEdgeThatClosesACycleAndLeavesThePipelineAsItWas() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM orders").connId("shop"));
        NodeRef clean = orders.then(p.code("Clean", Code.python("output_data = rows")));
        NodeRef score = clean.then(p.code("Score", Code.python("output_data = rows")));
        NodeRef rank = score.then(p.code("Rank", Code.python("output_data = rows")));
        String before = p.toJson();

        assertThatThrownBy(() -> rank.then(clean))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge rank_1 -> clean_1: it closes the cycle rank_1 -> clean_1"
                        + " -> score_1 -> rank_1");
        assertThatThrownBy(() -> score.then(score))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge score_1 -> score_1: it closes the cycle score_1 -> score_1");
        assertThat(p.toJson()).isEqualTo(before);

        clean.then(rank);
        assertThat(p.validate()).isEmpty();
    }

    @Test
    void refusesABranchThatClosesACycle() {
        Pipeline p = Pipeline.builder("Shop").build();
        NodeRef back = p.code("Back", Code.python("output_data = rows"));
        ConditionRef gate = back.then(p.conditionNode("Gate", Condition.options().expression("rows > 0")));

        assertThatThrownBy(() -> gate.when(back))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge gate_1 -> back_1: it closes the cycle gate_1 -> back_1"
                        + " -> gate_1");
    }
}
