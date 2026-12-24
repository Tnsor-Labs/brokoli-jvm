package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GroupTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SCRIPT = "output_data = {'columns': columns, 'rows': rows}";

    @Test
    void writesTheGroupWithItsNodesTheirEdgesAndHowItCollectsAsIr23() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        DatasetRef perTable = p.group("Per table", Group.options(NodeMap.over(tables).key("table_name"))
                .collect(Collect.LIST), g -> g.code("Read", Code.python(SCRIPT)).then(g.code("Shape", Code.python(SCRIPT))));
        p.sinkDb("Write", perTable, SinkDb.options().table("all_tables"));

        JsonNode ir = JSON.readTree(p.toJson());
        assertThat(perTable.nodeId()).isEqualTo("per_table_1");
        assertThat(ir.path("ir_version").stringValue()).isEqualTo("2.3");
        assertThat(ir.path("nodes")).hasSize(3);
        assertThat(ir.path("nodes").get(1).toString()).isEqualTo("""
                {"id":"per_table_1","type":"group","name":"Per table",\
                "config":{"map":{"over":"tables_1","key":"table_name"}},"capabilities":["compute","dataset-output"],\
                "collect":"list","nodes":[\
                {"id":"read_1","type":"code","name":"Read","config":{"language":"python","script":"%1$s"},\
                "capabilities":["compute"]},\
                {"id":"shape_1","type":"code","name":"Shape","config":{"language":"python","script":"%1$s"},\
                "capabilities":["compute"]}],\
                "edges":[{"from":"read_1","to":"shape_1"}]}""".formatted(SCRIPT));
        assertThat(ir.path("edges").toString()).isEqualTo("""
                [{"from":"tables_1","to":"per_table_1"},{"from":"per_table_1","to":"write_1"}]""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
        assertThat(p.validate()).isEmpty();
    }

    @Test
    void appendsTheOutputsOfTheRunsUnlessToldOtherwise() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        p.group("Per table", Group.options(NodeMap.over(tables)), g -> g.code("Read", Code.python(SCRIPT)));

        JsonNode group = JSON.readTree(p.toJson()).path("nodes").get(1);
        assertThat(group.path("collect").stringValue()).isEqualTo("union");
        assertThat(group.path("edges").toString()).isEqualTo("[]");
    }

    @Test
    void drawsTheEdgeFromEachCollectionOnceTheBodyHasRun() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);
        DatasetRef owners = p.sourceDb("Owners", SourceDb.options().query("SELECT owner FROM owners"));
        DatasetRef audit = p.sourceDb("Audit", SourceDb.options().query("SELECT 1"));
        NodeRef log = p.sinkFile("Log", SinkFile.options().path("/audit.csv"));

        p.group("Per table", Group.options(NodeMap.zip("table", tables).and("owner", owners)), g -> {
            g.code("Read", Code.python(SCRIPT));
            audit.then(log);
        });

        assertThat(JSON.readTree(p.toJson()).path("edges").toString()).isEqualTo("""
                [{"from":"audit_1","to":"log_1"},{"from":"tables_1","to":"per_table_1"},\
                {"from":"owners_1","to":"per_table_1"}]""");
    }

    @Test
    void takesItsIdFromTheNodeKey() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        assertThat(p.group("Per table", Group.options(NodeMap.over(tables)).nodeKey("each_table"),
                g -> g.code("Read", Code.python(SCRIPT))).nodeId()).isEqualTo("each_table");
    }

    @Test
    void nestsAGroupThatRunsOncePerItemOfANodeOfTheOuterGroup() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        p.group("Per table", Group.options(NodeMap.over(tables)), outer -> {
            DatasetRef partitions = outer.sourceDb("Partitions", SourceDb.options().query("SELECT part FROM parts"));
            outer.group("Per partition", Group.options(NodeMap.over(partitions).key("part")),
                    inner -> inner.code("Load", Code.python(SCRIPT)));
        });

        JsonNode outer = JSON.readTree(p.toJson()).path("nodes").get(1);
        assertThat(outer.path("nodes").get(1).path("id").stringValue()).isEqualTo("per_partition_1");
        assertThat(outer.path("nodes").get(1).path("nodes").get(0).path("id").stringValue()).isEqualTo("load_1");
        assertThat(outer.path("edges").toString()).isEqualTo("""
                [{"from":"partitions_1","to":"per_partition_1"}]""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void routesEachItemWithAConditionInTheGroup() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        p.group("Per table", Group.options(NodeMap.over(tables)), g -> {
            ConditionRef big = g.conditionNode("Big", g.code("Read", Code.python(SCRIPT)),
                    Condition.options().expression("row_count > 0"));
            big.when(g.code("Load", Code.python(SCRIPT)));
        });

        JsonNode ir = JSON.readTree(p.toJson());
        assertThat(ir.path("ir_version").stringValue()).isEqualTo("2.3");
        assertThat(ir.path("nodes").get(1).path("edges").toString()).isEqualTo("""
                [{"from":"read_1","to":"big_1"},{"from":"big_1","to":"load_1","condition":true}]""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void rendersTheNodesOfAGroupInTheOrderOfTheirIds() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        p.group("Per table", Group.options(NodeMap.over(tables)), g -> g.code("Zeta", Code.python(SCRIPT))
                .then(g.code("Alpha", Code.python(SCRIPT))));

        JsonNode rendered = JSON.readTree(p.render());
        JsonNode inner = rendered.path("nodes").get(0).path("nodes");
        assertThat(inner.get(0).path("id").stringValue()).isEqualTo("alpha_1");
        assertThat(inner.get(1).path("id").stringValue()).isEqualTo("zeta_1");
    }

    @Test
    void refusesAGroupWithNoNode() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        assertThatThrownBy(() -> p.group("Per table", Group.options(NodeMap.over(tables)), g -> {
        }))
                .isInstanceOf(PipelineException.class)
                .hasMessage("group per_table_1 has no node, and the server refuses a group without one; add the"
                        + " group's nodes in its body");
    }

    @Test
    void refusesAGroupThatStartsAtTwoNodes() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        assertThatThrownBy(() -> p.group("Per table", Group.options(NodeMap.over(tables)), g -> {
            NodeRef left = g.code("Left", Code.python(SCRIPT));
            NodeRef right = g.code("Right", Code.python(SCRIPT));
            g.union("Both", left, right);
        }))
                .isInstanceOf(PipelineException.class)
                .hasMessage("group per_table_1 has 2 nodes with no input from the group [left_1, right_1], and the"
                        + " server refuses a group without exactly one, the node each item goes to; draw edges between"
                        + " them so the group starts at one node");
    }

    @Test
    void refusesAGroupThatEndsAtTwoNodes() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        assertThatThrownBy(() -> p.group("Per table", Group.options(NodeMap.over(tables)), g -> {
            NodeRef read = g.code("Read", Code.python(SCRIPT));
            g.code("Left", read, Code.python(SCRIPT));
            g.code("Right", read, Code.python(SCRIPT));
        }))
                .isInstanceOf(PipelineException.class)
                .hasMessage("group per_table_1 has 2 nodes with no output to the group [left_1, right_1], and the"
                        + " server refuses a group without exactly one, the node whose output is the group's output;"
                        + " draw edges so the group ends at one node");
    }

    @Test
    void refusesANodeInAGroupThatRunsOncePerItemUnlessItIsAGroup() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        assertThatThrownBy(() -> p.group("Per table", Group.options(NodeMap.over(tables)), g -> {
            DatasetRef partitions = g.sourceDb("Partitions", SourceDb.options().query("SELECT part FROM parts"));
            g.code("Load", Code.python(SCRIPT).map(NodeMap.over(partitions)));
        }))
                .isInstanceOf(PipelineException.class)
                .hasMessage("node load_1 is in group per_table_1 and runs once per item of a collection, which the"
                        + " server refuses for a node in a group unless it is a group; give the map to the group, or add"
                        + " the node outside it");
    }

    @Test
    void refusesAnEdgeIntoTheGroupFromANodeOutsideIt() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        assertThatThrownBy(() -> p.group("Per table", Group.options(NodeMap.over(tables)),
                g -> g.code("Read", tables, Code.python(SCRIPT))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge tables_1 -> read_1: tables_1 is in no group and read_1 is in"
                        + " group per_table_1, and a group's nodes have edges only to nodes of the same group; the"
                        + " group gets its input from its map, and the nodes after it read its output");
    }

    @Test
    void refusesAnEdgeOutOfTheGroupToANodeOutsideIt() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);
        NodeRef[] read = new NodeRef[1];
        p.group("Per table", Group.options(NodeMap.over(tables)), g -> read[0] = g.code("Read", Code.python(SCRIPT)));
        NodeRef write = p.sinkFile("Write", SinkFile.options().path("/out.csv"));

        assertThatThrownBy(() -> read[0].then(write))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge read_1 -> write_1: read_1 is in group per_table_1 and write_1"
                        + " is in no group, and a group's nodes have edges only to nodes of the same group; the group"
                        + " gets its input from its map, and the nodes after it read its output");
    }

    @Test
    void refusesABranchFromAConditionOutsideTheGroupToANodeInIt() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);
        ConditionRef any = p.conditionNode("Any", tables, Condition.options().expression("row_count > 0"));

        assertThatThrownBy(() -> p.group("Per table", Group.options(NodeMap.over(tables)),
                g -> any.when(g.code("Read", Code.python(SCRIPT)))))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("the server refuses the edge any_1 -> read_1: any_1 is in no group and read_1 is"
                        + " in group per_table_1");
    }

    @Test
    void refusesAGroupInAGroupOverACollectionOutsideTheOuterGroup() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);

        assertThatThrownBy(() -> p.group("Per table", Group.options(NodeMap.over(tables)),
                outer -> outer.group("Again", Group.options(NodeMap.over(tables)),
                        inner -> inner.code("Load", Code.python(SCRIPT)))))
                .isInstanceOf(PipelineException.class)
                .hasMessageStartingWith("the server refuses the edge tables_1 -> again_1: tables_1 is in no group and"
                        + " again_1 is in group per_table_1");
    }

    @Test
    void refusesACollectionOfAnotherPipeline() {
        Pipeline p = Pipeline.builder("Tables").build();
        Pipeline other = Pipeline.builder("Other").build();
        DatasetRef foreign = tables(other);

        assertThatThrownBy(() -> p.group("Per table", Group.options(NodeMap.over(foreign)),
                g -> g.code("Read", Code.python(SCRIPT))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("nodes from different pipelines cannot be connected: tables_1 is not a node of pipeline"
                        + " Tables");
    }

    @Test
    void leavesThePipelineAsItWasWhenTheBodyThrows() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);
        String before = p.toJson();
        IllegalStateException stopped = new IllegalStateException("stopped");

        assertThatThrownBy(() -> p.group("Per table", Group.options(NodeMap.over(tables)), g -> {
            g.code("Read", Code.python(SCRIPT));
            throw stopped;
        })).isSameAs(stopped);

        assertThat(p.toJson()).isEqualTo(before);
        assertThat(p.code("Read", tables, Code.python(SCRIPT)).nodeId()).isEqualTo("read_1");
        assertThat(JSON.readTree(p.toJson()).path("ir_version").stringValue()).isEqualTo("2.0");
    }

    @Test
    void leavesThePipelineAsItWasWhenTheGroupIsRefused() {
        Pipeline p = Pipeline.builder("Tables").build();
        DatasetRef tables = tables(p);
        String before = p.toJson();

        assertThatThrownBy(() -> p.group("Per table", Group.options(NodeMap.over(tables)), g -> {
            g.code("Left", Code.python(SCRIPT));
            g.code("Right", Code.python(SCRIPT));
        })).isInstanceOf(PipelineException.class);

        assertThat(p.toJson()).isEqualTo(before);
        assertThat(p.group("Per table", Group.options(NodeMap.over(tables)),
                g -> g.code("Left", Code.python(SCRIPT))).nodeId()).isEqualTo("per_table_1");
    }

    @Test
    void findsNoNodeToStartWithWhenOnlyANodeInAGroupIsOneAsThePythonSdkDoes() {
        Pipeline p = Pipeline.builder("Tables").build();
        NodeRef names = p.transform("Names", Transform.options());

        p.group("Per name", Group.options(NodeMap.over(names)),
                g -> g.sourceDb("Read", SourceDb.options().query("SELECT 1")));

        assertThat(p.validate()).containsExactly("pipeline Tables has no node to start with, such as a source, a"
                + " dbt, a migrate, a task with no input port, or a code, bash or wait that no edge leads to, and the"
                + " server refuses a pipeline without one");
    }

    @Test
    void refusesOptionsWithoutAMapACollectOrAValidNodeKey() {
        Pipeline p = Pipeline.builder("Tables").build();
        NodeMap map = NodeMap.over(tables(p));

        assertThatThrownBy(() -> Group.options(null)).isInstanceOf(NullPointerException.class).hasMessage("map");
        assertThatThrownBy(() -> Group.options(map).collect(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("collect");
        assertThatThrownBy(() -> Group.options(map).nodeKey("Per Table"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("node key Per Table does not match [a-z][a-z0-9_-]{0,63}");
        assertThatThrownBy(() -> new Group(map, Collect.NONE, Optional.of("1st")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static DatasetRef tables(Pipeline p) {
        return p.sourceDb("Tables", SourceDb.options().query("SELECT table_name FROM tables"));
    }
}
