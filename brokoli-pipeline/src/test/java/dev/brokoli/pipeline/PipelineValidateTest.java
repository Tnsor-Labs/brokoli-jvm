package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PipelineValidateTest {

    private static final String NO_START = "pipeline Shop has no node to start with, such as a source, a dbt, a"
            + " migrate, a task with no input port, or a code, bash or wait that no edge leads to, and the server refuses a"
            + " pipeline without one";
    private static final String NO_EDGE = " has no edge, and the server refuses a node with no edge in a pipeline of"
            + " more than one node, a migrate excepted";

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
        assertThat(p.validate()).containsExactly("node models_1" + NO_EDGE);
    }

    @Test
    void takesAPipelineThatStartsWithACodeABashOrAWait() {
        List<Function<Pipeline, NodeRef>> starts = List.of(
                p -> p.code("Start", Code.python("output_data = rows")),
                p -> p.bash("Start", Bash.options().command("echo ready")),
                p -> p.wait("Start", Wait.fileExists("/in/ready")));

        assertThat(starts).allSatisfy(start -> {
            Pipeline p = Pipeline.builder("Shop").build();
            NodeRef first = start.apply(p);
            assertThat(p.validate()).isEmpty();

            first.then(p.transform("Clean", Transform.options()));
            assertThat(p.validate()).isEmpty();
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
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM orders").connId("shop"));
        ConditionRef gate = orders.then(p.conditionNode("Gate", Condition.options().expression("rows > 0")));
        NodeRef back = p.code("Back", Code.python("output_data = rows"));
        back.then(gate);

        assertThatThrownBy(() -> gate.when(back))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge gate_1 -> back_1: it closes the cycle gate_1 -> back_1"
                        + " -> gate_1");
    }
}
