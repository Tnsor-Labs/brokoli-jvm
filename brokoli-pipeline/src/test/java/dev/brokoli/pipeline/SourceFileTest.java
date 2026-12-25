package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SourceFileTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesTheSchemaAfterTheFormatAndBeforeTheConnectionAsThePythonSdkDoes() {
        Pipeline p = Pipeline.builder("Lake").build();

        p.sourceFile("Read", SourceFile.options()
                .connId("lake")
                .schema(DatasetSchema.of(Column.of("id", DataType.int64())).open())
                .path("/data/in.csv"));

        assertThat(JSON.readTree(p.toJson()).path("nodes").get(0).path("config").toString()).isEqualTo("""
                {"path":"/data/in.csv","format":"csv",\
                "schema":{"contract":"brokoli.dataset-schema/v1","columns":[{"name":"id","type":{"kind":"int64"}}],\
                "additional_columns":"open"},"conn_id":"lake"}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void writesThePickAndTheMoveAfterTheConnectionAndBeforeTheRetriesAsThePythonSdkDoes() {
        Pipeline p = Pipeline.builder("Lake").build();

        p.sourceFile("Read", SourceFile.options()
                .afterRead(AfterRead.moveTo("archive/"))
                .pick(FilePick.NEWEST)
                .retries(1)
                .pool("files")
                .connId("partner")
                .format("json")
                .path("inbound/orders_*.json"));

        assertThat(JSON.readTree(p.toJson()).path("nodes").get(0).path("config").toString()).isEqualTo("""
                {"path":"inbound/orders_*.json","format":"json","conn_id":"partner","pick":"newest",\
                "after_read":{"move_to":"archive/"},"max_retries":1,"retry_backoff":"exponential","pool":"files"}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesAPatternTheServerCannotPickAFileFromAndLeavesThePipelineAsItWas() {
        Pipeline p = Pipeline.builder("Lake").build();
        String before = p.toJson();

        for (String path : List.of("inbound/", "/")) {
            assertThatThrownBy(() -> p.sourceFile("Read", picked(path)))
                    .isInstanceOf(PipelineException.class)
                    .hasMessage("source_file Read: the path " + path + " ends in a slash; name the files to pick from,"
                            + " such as " + path + "*.csv");
        }
        for (String path : List.of("in*/a.csv", "in?/a.csv", "*/b/a_*.csv")) {
            assertThatThrownBy(() -> p.sourceFile("Read", picked(path)))
                    .isInstanceOf(PipelineException.class)
                    .hasMessage("source_file Read: the path " + path + " has a wildcard in a directory, and only the"
                            + " file name can be a pattern");
        }
        assertThat(p.toJson()).isEqualTo(before);

        for (String path : List.of("", "a_*.csv", "inbound/a_?.csv", "*_${interval.start|date:YYYY/MM}.csv")) {
            assertThat(p.sourceFile("Picked", picked(path)).nodeId()).startsWith("picked_");
        }
        assertThat(p.sourceFile("Literal", SourceFile.options().path("in*/a[1].csv")).nodeId()).isEqualTo("literal_1");
        assertThat(p.sourceFile("Folder", SourceFile.options().path("inbound/")).nodeId()).isEqualTo("folder_1");
    }

    @Test
    void refusesAMoveToTheDirectoryTheFileIsReadFrom() {
        Pipeline p = Pipeline.builder("Lake").build();
        String before = p.toJson();

        for (List<String> same : List.of(
                List.of("inbound/a.csv", "./inbound//"),
                List.of("inbound/a.csv", " inbound "),
                List.of("a.csv", "./"),
                List.of("//a.csv", "/"),
                List.of("old/../inbound/a.csv", "inbound"),
                List.of("/../inbound/a.csv", "/inbound"))) {
            assertThatThrownBy(() -> p.sourceFile("Read", moved(same.get(0), same.get(1))))
                    .isInstanceOf(PipelineException.class)
                    .hasMessage("source_file Read: the file cannot move to " + same.get(1).strip() + " after the read,"
                            + " because that is the directory it is read from");
        }
        assertThat(p.toJson()).isEqualTo(before);

        for (List<String> other : List.of(
                List.of("inbound/a.csv", "inbound/done"),
                List.of("inbound/a.csv", "/inbound"),
                List.of("../a.csv", "."),
                List.of("../../a.csv", "./"),
                List.of("", "./"),
                List.of("inbound/a_${param.day}.csv", "inbound"),
                List.of("inbound/a.csv", "${param.archive}"))) {
            assertThat(p.sourceFile("Moved", moved(other.get(0), other.get(1))).nodeId()).startsWith("moved_");
        }
    }

    @Test
    void refusesAMoveThatNamesNoDirectoryOrOneAbove() {
        assertThatThrownBy(() -> AfterRead.moveTo(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the directory \" \" the file moves to is blank");
        for (String above : List.of("..", " ../archive", "archive/../..", "${param.root}/../archive")) {
            assertThatThrownBy(() -> AfterRead.moveTo(above))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the directory " + above + " the file moves to has a .. part, which the server"
                            + " refuses");
        }
        assertThatThrownBy(() -> AfterRead.moveTo(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("moveTo");
        assertThat(AfterRead.moveTo("archive/..2026").moveTo()).isEqualTo("archive/..2026");
    }

    @Test
    void refusesAMoveInAGroupAndLeavesThePipelineAsItWas() {
        Pipeline p = Pipeline.builder("Lake").build();
        DatasetRef days = p.sourceDb("Days", SourceDb.options().query("SELECT day FROM days"));
        Group perDay = Group.options(NodeMap.over(days));
        String before = p.toJson();

        assertThatThrownBy(() -> p.group("Per day", perDay,
                g -> g.sourceFile("Read", moved("inbound/a.csv", "archive/"))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_file Read: it is in group per_day_1 and moves its file after the read, which the"
                        + " server refuses because each item would move the file; read the file outside the group");
        assertThat(p.toJson()).isEqualTo(before);

        p.group("Per day", perDay, g -> g.sourceFile("Read", picked("inbound/a_*.csv")));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesANullPickAndMove() {
        assertThatThrownBy(() -> SourceFile.options().pick(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("pick");
        assertThatThrownBy(() -> SourceFile.options().afterRead(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("afterRead");
    }

    @Test
    void keepsThePickAndTheMoveWhenTheOtherOptionsAreSetAfterThem() {
        AfterRead archive = AfterRead.moveTo("archive/");
        SourceFile options = SourceFile.options().pick(FilePick.NEWEST).afterRead(archive).path("inbound/*.csv")
                .format("json").connId("partner").schema(DatasetSchema.of(Column.of("id", DataType.int64())))
                .retries(1);

        assertThat(options.pick()).contains(FilePick.NEWEST);
        assertThat(options.afterRead()).contains(archive);
        assertThat(options.schema()).isPresent();
    }

    private static SourceFile picked(String path) {
        return SourceFile.options().path(path).pick(FilePick.NEWEST);
    }

    private static SourceFile moved(String path, String directory) {
        return SourceFile.options().path(path).afterRead(AfterRead.moveTo(directory));
    }
}
