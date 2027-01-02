package dev.brokoli.pipeline;

import dev.brokoli.bundle.internal.CanonicalJson;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PortRulesTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path REFERENCE =
            Path.of(System.getProperty("brokoli.python-reference", "../python-reference"));
    private static final String TASK_CLASS = PortRulesTest.class.getName();
    private static final String ROWS = """
            {"value":{"kind":"dataset","row":{"kind":"unknown"}}}""";
    private static final String MAYBE_ROWS = """
            {"value":{"kind":"dataset","row":{"kind":"unknown"}},"cardinality":"optional"}""";
    private static final String ORDERS = """
            {"value":{"kind":"dataset","row":{"kind":"record","fields":[\
            {"name":"id","type":{"kind":"int64"},"required":true},\
            {"name":"amount","type":{"kind":"float64","nullable":true},"required":true}],\
            "additional_fields":false}}}""";
    private static final String COUNT = """
            {"value":{"kind":"scalar","type":{"kind":"int64"}}}""";
    private static final String FILE = """
            {"value":{"kind":"artifact"}}""";
    private static final String FILES = """
            {"value":{"kind":"collection","items":{"kind":"artifact"},"ordered":false,\
            "item_key":{"kind":"string"}}}""";
    private static final String TEXT = """
            {"value":{"kind":"scalar","type":{"kind":"string"}}}""";
    private static final String RESULT = "\"result\":" + ROWS;
    private static final String INPUT = "\"input\":" + ROWS;
    private static final String TASK_FILE = """
            {"format":"brokoli.jvm-tasks/v1","class":"%s","tasks":[%s]}
            """.formatted(TASK_CLASS, String.join(",",
            task("split", "Split", INPUT, "\"result\":" + ORDERS + ",\"refunds\":" + ROWS + ",\"rejected\":"
                    + MAYBE_ROWS + ",\"archive\":" + FILE + ",\"count\":" + COUNT, "null"),
            task("report", "Report", "\"paid\":" + ROWS + ",\"returned\":" + ROWS + ",\"count\":" + COUNT
                    + ",\"file\":" + FILE, RESULT, """
                    {"limit":{"type":{"kind":"int64"},"required":false,"default":5}}"""),
            task("count", "Count", INPUT, RESULT, "null"),
            task("export", "Export", INPUT, "\"result\":" + FILE, "null"),
            task("total", "Total", INPUT, "\"result\":" + COUNT, "null"),
            task("label", "Label", INPUT, "\"result\":" + TEXT, "null"),
            task("where", "Where", "\"input\":" + FILE, RESULT, "null"),
            task("pages", "Pages", INPUT, "\"result\":" + FILES.replace("\"artifact\"",
                    "\"artifact\",\"media_types\":[\"text/csv\"]"), "null"),
            task("receipts", "Parts", INPUT, "\"receipts\":" + FILES + ",\"count\":" + COUNT, "null"),
            task("album", "Album", "\"input\":" + FILES, RESULT, "null"),
            task("inspect", "Check", "\"receipts\":" + FILES + ",\"count\":" + COUNT, RESULT, "null"),
            task("divide", "Split", INPUT, RESULT + ",\"refunds\":" + ROWS + ",\"count\":" + COUNT, "null"),
            task("check", "Check", "\"input\":" + COUNT, RESULT, "null"),
            task("compare", "Compare", INPUT + ",\"previous\":" + ROWS, RESULT, "null"),
            task("parts", "Parts", INPUT, "\"orders\":" + ROWS + ",\"refunds\":" + ROWS, "null"),
            task("both", "Both", "\"paid\":" + ROWS + ",\"returned\":" + ROWS, RESULT, "null"),
            task("either", "Either", "\"paid\":" + MAYBE_ROWS + ",\"returned\":" + MAYBE_ROWS, RESULT, "null"),
            task("limited", "Limited", INPUT, RESULT, """
                    {"returned":{"type":{"kind":"int64"},"required":true}}""")));

    @TempDir
    Path folder;

    private Pipeline p;
    private DatasetRef payments;

    @BeforeEach
    void startAPipeline() throws IOException {
        p = Pipeline.builder("Payments").project(project(folder)).build();
        payments = p.sourceFile("Payments", SourceFile.options().path("/data/payments.csv"));
    }

    static TaskProject project(Path folder) throws IOException {
        Path classes = folder.resolve("port-classes");
        write(classes.resolve("META-INF/brokoli/tasks/" + TASK_CLASS + ".json"), TASK_FILE);
        write(classes.resolve(TASK_CLASS.replace('.', '/') + ".class"), "class");
        write(classes.resolve(TASK_CLASS.replace('.', '/') + "_BrokoliTasks.class"), "entry");
        return TaskProject.of(classes, List.of());
    }

    @Test
    void connectsNamedOutputsAndInputsAsThePythonSdkDoes() throws IOException {
        Pipeline ports = Pipeline.builder("Task ports").pipelineId("task-ports").project(project(folder)).build();
        DatasetRef read = ports.sourceFile("Payments", SourceFile.options().path("/data/payments.csv"));
        NodeRef parts = ports.task(PortRulesTest.class, "split", TaskNode.options().retries(2), read);
        ports.task(PortRulesTest.class, "report", TaskNode.options()
                        .input("count", parts.output("count"))
                        .input("file", parts.output("archive")),
                parts.output("result"), parts.output("refunds"));
        ports.task(PortRulesTest.class, "count", parts.output("rejected"));
        parts.output("refunds").then(ports.sinkFile("Refunds",
                SinkFile.options().path("/data/refunds.csv").format("csv")));

        assertSameAsPython(ports, REFERENCE.resolve("expected"), "task_ports");
    }

    @Test
    void connectsPortsThatNeedNoNameAndOutputsIntoOtherNodesAsThePythonSdkDoes() throws IOException {
        Pipeline ports = Pipeline.builder("Task ports defaults").pipelineId("task-ports-defaults")
                .project(project(folder)).build();
        DatasetRef read = ports.sourceFile("Payments", SourceFile.options().path("/data/payments.csv"));
        NodeRef parts = read.then(ports.task(PortRulesTest.class, "divide"));
        NodeRef orders = parts.output("result");
        NodeRef refunds = parts.output("refunds");
        parts.then(ports.sinkFile("Orders", SinkFile.options().path("/data/orders.csv").format("csv")));
        parts.output("count").then(ports.task(PortRulesTest.class, "check"));
        ports.task(PortRulesTest.class, "compare", TaskNode.options().input("previous", orders), read);
        ports.join("Pair", orders, refunds, Join.options().on("id"));
        ports.union("Merge", refunds, orders, refunds);
        ports.conditionNode("Any", refunds, Condition.options().expression("row_count > 0"))
                .when(ports.sinkFile("Refunds", SinkFile.options().path("/data/refunds.csv").format("csv")));

        assertSameAsPython(ports, REFERENCE.resolve("local/expected"), "task_ports_defaults");
    }

    @Test
    void connectsAFileAndAValueThatAreTheOnlyResultAsThePythonSdkDoes() throws IOException {
        Pipeline results = Pipeline.builder("Task results").pipelineId("task-results").project(project(folder))
                .build();
        DatasetRef read = results.sourceFile("Payments", SourceFile.options().path("/data/payments.csv"));
        results.task(PortRulesTest.class, "where", results.task(PortRulesTest.class, "export", read));
        results.task(PortRulesTest.class, "check", results.task(PortRulesTest.class, "total", read));
        results.task(PortRulesTest.class, "label", read);

        assertSameAsPython(results, REFERENCE.resolve("local/expected"), "task_results");
    }

    @Test
    void connectsSeveralFilesAsThePythonSdkDoes() throws IOException {
        Pipeline files = Pipeline.builder("Task files").pipelineId("task-files").project(project(folder)).build();
        DatasetRef read = files.sourceFile("Payments", SourceFile.options().path("/data/payments.csv"));
        files.task(PortRulesTest.class, "album", files.task(PortRulesTest.class, "pages", read));
        NodeRef parts = files.task(PortRulesTest.class, "receipts", read);
        files.task(PortRulesTest.class, "inspect", parts.output("receipts"), parts.output("count"));

        assertSameAsPython(files, REFERENCE.resolve("local/expected"), "task_files");
    }

    @Test
    void takesEveryInputByName() {
        NodeRef parts = p.task(PortRulesTest.class, "parts",
                TaskNode.options().input("input", payments));
        p.task(PortRulesTest.class, "both",
                TaskNode.options().input("returned", parts.output("refunds")).input("paid", parts.output("orders")));

        assertThat(edges()).isEqualTo(JSON.readTree("""
                [{"from":"payments_1","to":"parts_1"},\
                {"from":"parts_1","to":"both_1","from_port":"refunds","to_port":"returned"},\
                {"from":"parts_1","to":"both_1","from_port":"orders","to_port":"paid"}]"""));
        assertThat(p.validate()).isEmpty();
    }

    @Test
    void drawsAnEdgeFromEachOutputOnceAndOneNodeIntoTwoInputs() {
        NodeRef parts = payments.then(p.task(PortRulesTest.class, "parts"));
        NodeRef clean = p.transform("Clean", Transform.options());
        parts.output("orders").then(clean);
        parts.output("refunds").then(clean);
        parts.output("orders").then(clean);
        p.task(PortRulesTest.class, "both", payments, payments);

        assertThat(edges()).isEqualTo(JSON.readTree("""
                [{"from":"payments_1","to":"parts_1"},\
                {"from":"parts_1","to":"clean_1","from_port":"orders"},\
                {"from":"parts_1","to":"clean_1","from_port":"refunds"},\
                {"from":"payments_1","to":"both_1","to_port":"paid"},\
                {"from":"payments_1","to":"both_1","to_port":"returned"}]"""));
    }

    @Test
    void theOneOutputOfANodeNeedsNoName() {
        NodeRef count = payments.output("result").then(p.task(PortRulesTest.class, "count"));

        count.output("result").then(p.transform("Clean", Transform.options()));

        assertThat(edges()).isEqualTo(JSON.readTree("""
                [{"from":"payments_1","to":"count_1"},{"from":"count_1","to":"clean_1"}]"""));
    }

    @Test
    void startsAPipelineWithATaskWhoseInputsMayAllBeLeftOut() {
        Pipeline alone = Pipeline.builder("Alone").project(project()).build();

        alone.task(PortRulesTest.class, "either");

        assertThat(alone.validate()).isEmpty();
    }

    @Test
    void refusesAnOutputTheNodeDoesNotHave() {
        NodeRef parts = p.task(PortRulesTest.class, "parts", payments);

        assertThatThrownBy(() -> parts.output("returns")).isInstanceOf(PipelineException.class)
                .hasMessage("node parts_1 has no output returns, it has orders, refunds");
        assertThatThrownBy(() -> payments.output("orders")).isInstanceOf(PipelineException.class)
                .hasMessage("node payments_1 has no output orders, it has result");
        assertThatThrownBy(() -> parts.output(null)).isInstanceOf(NullPointerException.class).hasMessage("name");
    }

    @Test
    void refusesAnEdgeThatNamesNoOutputOfATaskWithSeveral() {
        NodeRef parts = p.task(PortRulesTest.class, "parts", payments);

        refuses(() -> p.transform("Clean", parts, Transform.options()), "the edge parts_1 -> clean_1 does not say which"
                + " output of parts_1 it is from, and the node has orders, refunds; name one, such as"
                + " output(\"orders\")");
    }

    @Test
    void refusesInputsThatDoNotFitTheTask() {
        refuses(() -> p.task(PortRulesTest.class, "count", payments, payments), "task Count takes 1 input, and 2 were"
                + " given; a union before it makes one input of several nodes");
        refuses(() -> p.task(PortRulesTest.class, "both", payments, payments, payments), "task Both takes 2 inputs, and"
                + " 3 were given; a union before it makes one input of several nodes");
        refuses(() -> p.task(PortRulesTest.class, "both", TaskNode.options().input("payed", payments), payments),
                "task Both has no input payed, it has the inputs paid, returned");
        refuses(() -> p.task(PortRulesTest.class, "both", TaskNode.options().input("paid", payments), payments),
                "task Both was given the input paid twice");
        refuses(() -> p.task(PortRulesTest.class, "both", payments), "task Both has no node for the input returned;"
                + " give it one in the order of the parameters or with TaskNode.options().input(\"returned\", node), or"
                + " make the parameter @Nullable");
    }

    @Test
    void refusesASecondNodeIntoAnInputAndAnEdgeThatNamesNoInput() {
        DatasetRef other = p.sourceFile("Other", SourceFile.options().path("/data/other.csv"));
        NodeRef count = p.task(PortRulesTest.class, "count", payments);
        NodeRef either = p.task(PortRulesTest.class, "either", payments);

        refuses(() -> other.then(count), "the edge other_1 -> count_1 is one too many: the input input of a task takes"
                + " one node, and payments_1 goes into it; a union before the task makes one input of several nodes");
        refuses(() -> other.then(either), "the edge other_1 -> either_1 does not say which input of either_1 it goes"
                + " into, and the node has the inputs paid, returned; give the inputs to task(...) when you add the"
                + " node");
        payments.then(count);
        assertThat(edges()).hasSize(2);
    }

    @Test
    void refusesSeveralPortsWhereANodeRunsOncePerItem() {
        NodeRef parts = p.task(PortRulesTest.class, "parts", payments);
        NodeMap map = NodeMap.over(payments);

        refuses(() -> p.task(PortRulesTest.class, "parts", TaskNode.options().map(map)), "task Parts runs once per"
                + " item, where a task has one result, but it has the outputs orders, refunds; name them in a task"
                + " after it");
        refuses(() -> p.task(PortRulesTest.class, "both", TaskNode.options().map(map)), "task Both runs once per item,"
                + " where a task has one input, but it has the inputs paid, returned");
        refuses(() -> p.group("Each", Group.options(map), g -> g.task(PortRulesTest.class, "parts")), "task Parts is in"
                + " group each_1, where a task has one result, but it has the outputs orders, refunds; name them in a"
                + " task after it");
        refuses(() -> p.task(PortRulesTest.class, "count",
                TaskNode.options().map(NodeMap.over(parts.output("orders")))), "the server refuses the edge parts_1 ->"
                + " count_1: node count_1 runs once per item, and an edge into such a node cannot name an output; add a"
                + " node between them, such as a transform, that reads output orders");
    }

    @Test
    void takesSeveralNodesBeforeAMappedTask() {
        DatasetRef other = p.sourceFile("Other", SourceFile.options().path("/data/other.csv"));

        p.task(PortRulesTest.class, "count", TaskNode.options().map(NodeMap.over(payments)).input("input", other),
                other, payments);

        assertThat(edges()).isEqualTo(JSON.readTree("""
                [{"from":"other_1","to":"count_1"},{"from":"payments_1","to":"count_1"}]"""));
    }

    @Test
    void refusesARunParameterTheTaskWouldReadAsAnInputWithNoNode() {
        String refusal = "no node goes into the input returned of task Either, and the run has a parameter with that"
                + " name, which the task would read as the input; give the input a node, or the parameter another name";
        p.task(PortRulesTest.class, "either", payments);
        refuses(() -> p.task(PortRulesTest.class, "limited", payments), refusal);

        Pipeline after = Pipeline.builder("After").project(project()).build();
        DatasetRef read = after.sourceFile("Read", SourceFile.options().path("/in.csv"));
        after.task(PortRulesTest.class, "limited", read);
        assertThatThrownBy(() -> after.task(PortRulesTest.class, "either", read)).hasMessage(refusal);
        after.task(PortRulesTest.class, "either", read, read);

        Pipeline text = Pipeline.builder("Text").project(project()).params(Map.of("returned", "x")).build();
        assertThatThrownBy(() -> text.task(PortRulesTest.class, "either")).hasMessage(refusal);
    }

    @Test
    void joinsAndUnitesOnlyDifferentOutputs() {
        NodeRef parts = p.task(PortRulesTest.class, "parts", payments);
        NodeRef join = p.join("Pair", parts.output("orders"), payments, Join.options().on("id"));

        refuses(() -> parts.output("refunds").then(join), "the edge parts_1 -> pair_1 is one too many: node pair_1"
                + " (type join) takes exactly 2 inputs, and it already has parts_1 and payments_1");
        refuses(() -> p.join("Self", parts.output("orders"), parts.output("orders"), Join.options().on("id")),
                "join Self reads only parts_1; core runs a join of exactly two different inputs, so give one side its"
                        + " own node that reads the same rows");
        refuses(() -> p.union("Self", parts.output("orders"), parts.output("orders")),
                "union Self reads only parts_1; core runs a union of at least two different inputs");
    }

    private void refuses(Runnable call, String message) {
        String before = p.toJson();
        int bundles = p.taskBundles().size();
        assertThatThrownBy(call::run).isInstanceOf(PipelineException.class).hasMessage(message);
        assertThat(p.toJson()).isEqualTo(before);
        assertThat(p.taskBundles()).hasSize(bundles);
    }

    private TaskProject project() {
        return TaskProject.of(folder.resolve("port-classes"), List.of());
    }

    private JsonNode edges() {
        return JSON.readTree(p.toJson()).path("edges");
    }

    private static void assertSameAsPython(Pipeline pipeline, Path expected, String fixture) throws IOException {
        ObjectNode ir = (ObjectNode) JSON.readTree(pipeline.toJson());
        ir.findValues("task_bundle").forEach(bundle ->
                ((ObjectNode) bundle).put("digest", "sha256:" + "0".repeat(64)));
        assertThat(CanonicalJson.render(Normalization.normalize(ir)))
                .isEqualTo(Files.readString(expected.resolve(fixture + ".ir.json")));
        assertThat(CanonicalJson.digest(Normalization.normalize(ir)))
                .isEqualTo(Files.readString(expected.resolve(fixture + ".digest")).strip());
        assertThat(CoreSchema.pipelineErrors(pipeline.toJson())).isEmpty();
        assertThat(pipeline.validate()).isEmpty();
    }

    private static String task(String method, String name, String inputs, String outputs, String parameters) {
        return """
                {"method":"%1$s","entrypoint":"%2$s_BrokoliTasks#%1$s","name":"%3$s","effects":"pure","interface":\
                {"contract":"brokoli.task-interface/v1","inputs":{%4$s},"outputs":{%5$s}},"parameters":%6$s}"""
                .formatted(method, TASK_CLASS, name, inputs, outputs, parameters);
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }
}
