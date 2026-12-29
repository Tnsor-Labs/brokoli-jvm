package dev.brokoli.pipeline;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MappedTaskTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String TASK_CLASS = MappedTaskTest.class.getName();
    private static final String DATASET = """
            {"kind":"dataset","row":{"kind":"unknown"}}""";
    private static final String ARTIFACT = """
            {"kind":"artifact","media_types":["text/csv"]}""";
    private static final String TASK_FILE = """
            {"format":"brokoli.jvm-tasks/v1","class":"%1$s","tasks":[\
            %2$s,%3$s,%4$s,%5$s,%6$s,\
            {"method":"noop","entrypoint":"%1$s_BrokoliTasks#noop","name":"Noop","effects":"pure","interface":null,\
            "parameters":null}]}
            """.formatted(TASK_CLASS,
            task("score", "Score", "{\"input\":{\"value\":" + DATASET + "}}", DATASET),
            task("report", "Report", "{\"input\":{\"value\":" + DATASET + "}}", ARTIFACT),
            task("files", "Files", "{\"input\":{\"value\":" + DATASET + "}}",
                    collection(ARTIFACT)),
            task("batches", "Batches", "{\"input\":{\"value\":" + DATASET + "}}",
                    collection(DATASET)),
            task("emit", "Emit", "{}", DATASET));

    @TempDir
    Path folder;

    private TaskProject project;

    @BeforeEach
    void writeTheTaskProject() throws IOException {
        project = project(folder);
    }

    static TaskProject project(Path folder) throws IOException {
        Path classes = folder.resolve("classes");
        write(classes.resolve("META-INF/brokoli/tasks/" + TASK_CLASS + ".json"), TASK_FILE);
        write(classes.resolve(TASK_CLASS.replace('.', '/') + ".class"), "class");
        write(classes.resolve(TASK_CLASS.replace('.', '/') + "_BrokoliTasks.class"), "entry");
        return TaskProject.of(classes, List.of());
    }

    @Test
    void runsATaskOncePerItemWithAnEdgeFromItsCollectionAfterItsInputs() {
        Pipeline p = Pipeline.builder("Scores").project(project).build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/data/rows.json").format("json"));
        DatasetRef customers = p.sourceDb("Customers", SourceDb.options().query("SELECT id FROM c").connId("shop"));

        NodeRef score = p.task(MappedTaskTest.class, "score",
                TaskNode.options().map(NodeMap.over(customers).key("id")), rows);
        p.task(MappedTaskTest.class, "batches", TaskNode.options().map(NodeMap.over(customers)));

        JsonNode ir = JSON.readTree(p.toJson());
        String digest = p.taskBundles().get(0).digest();
        assertThat(score.nodeId()).isEqualTo("score_1");
        assertThat(ir.path("nodes").get(2).path("id").stringValue()).isEqualTo("score_1");
        assertThat(ir.path("nodes").get(2).path("config")).isEqualTo(JSON.readTree("""
                {"task_bundle":{"digest":"%s","format":"brokoli.task-bundle/v2"},\
                "map":{"over":"customers_1","key":"id"}}""".formatted(digest)));
        assertThat(ir.path("edges")).isEqualTo(JSON.readTree("""
                [{"from":"read_1","to":"score_1"},{"from":"customers_1","to":"score_1"},\
                {"from":"customers_1","to":"batches_1"}]"""));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void runsATaskThatOutputsArtifactsOncePerItem() {
        Pipeline p = Pipeline.builder("Reports").project(project).build();
        DatasetRef customers = p.sourceDb("Customers", SourceDb.options().query("SELECT id FROM c").connId("shop"));

        p.task(MappedTaskTest.class, "report", TaskNode.options().map(NodeMap.over(customers).key("id")));
        p.task(MappedTaskTest.class, "files", TaskNode.options().map(NodeMap.over(customers)));

        JsonNode nodes = JSON.readTree(p.toJson()).path("nodes");
        assertThat(nodes.get(1).path("config").path("map")).isEqualTo(JSON.readTree("""
                {"over":"customers_1","key":"id"}"""));
        assertThat(nodes.get(1).path("interface").path("outputs").path("result").path("value"))
                .isEqualTo(JSON.readTree(ARTIFACT));
        assertThat(nodes.get(2).path("config").path("map")).isEqualTo(JSON.readTree("""
                {"over":"customers_1"}"""));
        assertThat(nodes.get(2).path("interface").path("outputs").path("result").path("value"))
                .isEqualTo(JSON.readTree(collection(ARTIFACT)));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void runsATaskWithoutRowTypesOncePerItem() {
        Pipeline p = Pipeline.builder("Scores").project(project).build();
        DatasetRef customers = p.sourceDb("Customers", SourceDb.options().query("SELECT id FROM c").connId("shop"));

        p.task(MappedTaskTest.class, "noop", TaskNode.options().map(NodeMap.over(customers)));

        JsonNode noop = JSON.readTree(p.toJson()).path("nodes").get(1);
        assertThat(noop.path("config").path("map")).isEqualTo(JSON.readTree("""
                {"over":"customers_1"}"""));
        assertThat(noop.path("interface").path("inputs").path("input").path("value")).isEqualTo(JSON.readTree(DATASET));
        assertThat(p.validate()).isEmpty();
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesATaskTheServerCannotRunOncePerItemAndLeavesThePipelineAsItWas() {
        Pipeline p = Pipeline.builder("Scores").project(project).build();
        DatasetRef customers = p.sourceDb("Customers", SourceDb.options().query("SELECT id FROM c").connId("shop"));
        String before = p.toJson();

        assertThatThrownBy(() -> p.task(MappedTaskTest.class, "emit",
                TaskNode.options().map(NodeMap.over(customers))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("task Emit: " + TASK_CLASS + ".emit declares no input port, but a task that runs once per"
                        + " item receives each item as its input");
        assertThat(p.toJson()).isEqualTo(before);
        assertThat(p.taskBundles()).isEmpty();

        p.task(MappedTaskTest.class, "emit");
        assertThat(p.taskBundles()).hasSize(1);
    }

    @Test
    void refusesANullMap() {
        TaskNode options = TaskNode.options();

        assertThatThrownBy(() -> options.map(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("map");
    }

    private static String collection(String items) {
        return "{\"kind\":\"collection\",\"items\":" + items + ",\"ordered\":false,\"item_key\":{\"kind\":\"string\"}}";
    }

    private static String task(String method, String name, String inputs, String output) {
        return """
                {"method":"%1$s","entrypoint":"%2$s_BrokoliTasks#%1$s","name":"%3$s","effects":"pure","interface":\
                {"contract":"brokoli.task-interface/v1","inputs":%4$s,"outputs":{"result":{"value":%5$s}}},\
                "parameters":null}""".formatted(method, TASK_CLASS, name, inputs, output);
    }

    private static void write(Path file, String text) throws IOException {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8);
    }
}
