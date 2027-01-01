package dev.brokoli.task.processor;

import dev.brokoli.task.internal.TaskValueException;
import dev.brokoli.task.processor.TestCompiler.Compilation;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static dev.brokoli.task.processor.Fixtures.TASKS;
import static dev.brokoli.task.processor.Fixtures.compileTasks;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TaskPortsTest {

    private static final JsonMapper JSON = JsonMapper.builder()
            .enable(DeserializationFeature.USE_LONG_FOR_INTS)
            .build();

    private static final TypeReference<Map<String, Object>> KWARGS = new TypeReference<>() {
    };
    private static final Path EXPECTED = Path.of(
            System.getProperty("brokoli.python-reference", "../python-reference"), "expected", "task_ports.ir.json");

    private static final String SPLIT = """
            public record Order(long id, @Nullable Double amount) {
            }

            public record Parts(List<Order> result, Rows refunds, @Nullable Rows rejected, byte[] archive,
                    long count) {
            }

            @Task
            public static Parts split(Rows input) {
                return new Parts(
                        input.stream().map(row -> new Order(row.getLong("id"), row.getDouble("amount"))).toList(),
                        input.filter(row -> row.getDouble("amount") < 0),
                        input.isEmpty() ? input : null, new byte[] {1, 2, 3}, input.size());
            }
            """;

    private static final String REPORT = """
            @Task
            public static Rows report(Rows paid, @Input Rows returned, @Input long count, @Input Artifact file,
                    @Default("5") long limit) {
                return Rows.of(Row.of(Map.of("paid", paid.size(), "returned", returned.size(), "count", count,
                        "uri", file.uri(), "type", file.mediaType(), "size", file.sizeBytes(),
                        "checksum", file.checksum(), "limit", limit)));
            }
            """;

    private static final String FILE = """
            [{"uri": "blob://f", "media_type": "text/csv", "size_bytes": 3, "checksum": "sha256:0"}]""";

    @TempDir
    Path output;

    @Test
    void aRecordGivesAnOutputForEachComponentWithItsKindAsThePythonSdkWritesIt() {
        Compilation compilation = compileTasks(output, SPLIT);

        assertThat(compilation.errors()).isEmpty();
        assertThat(nodeInterface(compilation, "split")).isEqualTo(pythonInterface("split_1"));
        assertThat(compilation.task(TASKS, "split").get("parameters")).isEmpty();
    }

    @Test
    void anInputForEachMarkedParameterIsNamedAfterItAsThePythonSdkWritesIt() {
        Compilation compilation = compileTasks(output, REPORT);

        assertThat(compilation.errors()).isEmpty();
        assertThat(nodeInterface(compilation, "report")).isEqualTo(pythonInterface("report_1"));
        assertThat(compilation.task(TASKS, "report").get("parameters").toString()).isEqualTo("""
                {"limit": {"type": {"kind": "int64"}, "required": false, "default": 5}}""".replace(" ", ""));
    }

    @Test
    void aTaskReturnsAMapWithAValueForEachOutputAndLeavesOutANullableOne() {
        Compilation compilation = compileTasks(output, SPLIT);

        Map<?, ?> some = (Map<?, ?>) call(compilation, "split", """
                {"input": [{"id": 1, "amount": 2.5}, {"id": 2, "amount": -1.0}]}""");
        Map<?, ?> none = (Map<?, ?>) call(compilation, "split", "{}");

        assertThat(some.keySet().stream().map(String::valueOf)).containsExactly("result", "refunds", "archive",
                "count");
        assertThat(json(some.get("result"))).isEqualTo(json("""
                [{"id": 1, "amount": 2.5}, {"id": 2, "amount": -1.0}]"""));
        assertThat(json(some.get("refunds"))).isEqualTo(json("""
                [{"id": 2, "amount": -1.0}]"""));
        assertThat(some.get("archive")).isEqualTo(new byte[] {1, 2, 3});
        assertThat(some.get("count")).isEqualTo(2L);
        assertThat(none.get("rejected")).isEqualTo(List.of());
    }

    @Test
    void aTaskReadsEachInputUnderTheNameOfItsPort() {
        Compilation compilation = compileTasks(output, REPORT);

        Object result = call(compilation, "report", """
                {"paid": [{"id": 1}, {"id": 2}], "returned": [], "count": [{"total": 7}], "file": %s, "limit": 9,
                "other": 1}""".formatted(FILE));

        assertThat(json(result)).isEqualTo(json("""
                [{"paid": 2, "returned": 0, "count": 7, "uri": "blob://f", "type": "text/csv", "size": 3,
                "checksum": "sha256:0", "limit": 9}]"""));
    }

    @Test
    void aValueOfEveryTypeComesOutAndGoesInAsARowWithOneColumn() {
        Compilation compilation = compileTasks(output, """
                public enum Tier { gold, silver }

                public record Window(Instant start, Duration length) {
                }

                public record Values(int units, double weight, float ratio, boolean paid, String region,
                        BigDecimal price, LocalDate day, Instant at, Duration hold, Tier tier, List<String> tags,
                        Map<String, Long> counts, Window window) {
                }

                @Task
                public static Values copy(@Input int units, @Input double weight, @Input float ratio,
                        @Input boolean paid, @Input String region, @Input BigDecimal price, @Input LocalDate day,
                        @Input Instant at, @Input Duration hold, @Input Tier tier, @Input List<String> tags,
                        @Input Map<String, Long> counts, @Input Window window) {
                    return new Values(units, weight, ratio, paid, region, price, day, at, hold, tier, tags, counts,
                            window);
                }
                """);
        assertThat(compilation.errors()).isEmpty();
        JsonNode values = json("""
                {"units": 3, "weight": 2.5, "ratio": 0.5, "paid": true, "region": "eu",
                "price": {"$bptd": "decimal", "value": "12.50"}, "day": "2026-01-31",
                "at": {"$bptd": "timestamp", "value": "2026-01-31T10:00:00.500Z"},
                "hold": {"$bptd": "duration", "seconds": "90", "nanos": 0}, "tier": "silver", "tags": ["a", "b"],
                "counts": {"x": 1}, "window": {"start": {"$bptd": "timestamp", "value": "2026-01-31T00:00:00Z"},
                "length": {"$bptd": "duration", "seconds": "3600", "nanos": 0}}}""");
        Map<String, Object> rows = new LinkedHashMap<>();
        values.properties().forEach(value -> rows.put(value.getKey(), List.of(Map.of("any", value.getValue()))));

        Object result = call(compilation, "copy", JSON.writeValueAsString(rows));

        assertThat(json(result)).isEqualTo(values);
        JsonNode declared = nodeInterface(compilation, "copy");
        assertThat(declared.get("inputs")).isEqualTo(declared.get("outputs"));
        assertThat(declared.at("/inputs/units")).isEqualTo(json("""
                {"value": {"kind": "scalar", "type": {"kind": "int64", "minimum": "-2147483648",
                "maximum": "2147483647"}}}"""));
    }

    @Test
    void aNullableInputMayBeMissingAndIsThenNull() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows look(@Nullable Rows paid, @Input @Nullable Rows returned,
                        @Input @Nullable Long count, @Input @Nullable Artifact file) {
                    return Rows.of(Row.of(Map.of("seen", (paid == null) + " " + (returned == null) + " "
                            + (count == null) + " " + (file == null))));
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        JsonNode inputs = nodeInterface(compilation, "look").get("inputs");
        assertThat(inputs.propertyNames()).containsExactlyInAnyOrder("paid", "returned", "count", "file");
        inputs.values().forEach(input -> assertThat(input.get("cardinality").asString()).isEqualTo("optional"));
        assertThat(inputs.at("/count/value/type")).isEqualTo(json("{\"kind\": \"int64\"}"));
        assertThat(json(call(compilation, "look", "{}"))).isEqualTo(json("""
                [{"seen": "true true true true"}]"""));
        assertThat(json(call(compilation, "look", """
                {"paid": [], "returned": [], "count": [], "file": []}"""))).isEqualTo(json("""
                [{"seen": "false false true true"}]"""));
        assertThat(json(call(compilation, "look", """
                {"paid": [], "returned": [], "count": [{"n": 1}], "file": %s}""".formatted(FILE)))).isEqualTo(json("""
                [{"seen": "false false false false"}]"""));
    }

    @Test
    void theOnlyInputKeepsTheNameOfTheInputPortWhenItIsAValueOrAFile() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows half(@Input long number) {
                    return Rows.of(Row.of(Map.of("half", number / 2.0)));
                }

                @Task
                public static Rows where(@Input Artifact file) {
                    return Rows.of(Row.of(Map.of("uri", file.uri())));
                }

                @Task
                public static Rows marked(@Input Rows rows) {
                    return rows;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        assertThat(nodeInterface(compilation, "half").get("inputs")).isEqualTo(json("""
                {"input": {"value": {"kind": "scalar", "type": {"kind": "int64"}}}}"""));
        assertThat(nodeInterface(compilation, "where").get("inputs")).isEqualTo(json("""
                {"input": {"value": {"kind": "artifact"}}}"""));
        assertThat(nodeInterface(compilation, "marked").isNull()).isTrue();
        assertThat(json(call(compilation, "half", "{\"input\": [{\"result\": 3}]}"))).isEqualTo(json("""
                [{"half": 1.5}]"""));
        assertThat(json(call(compilation, "where", "{\"input\": " + FILE + "}"))).isEqualTo(json("""
                [{"uri": "blob://f"}]"""));
    }

    @Test
    void namesTheInputOrTheOutputThatHasAValueOfTheWrongForm() {
        Compilation compilation = compileTasks(output, REPORT + """
                public record Order(long id) {
                }

                public record Scores(List<Order> orders, double score) {
                }

                @Task
                public static Scores score(@Nullable List<Order> orders, @Input List<Order> more, @Input long count) {
                    return new Scores(orders, count / 0.0);
                }
                """);
        assertThat(compilation.errors()).isEmpty();

        assertThatThrownBy(() -> call(compilation, "report", "{\"count\": []}"))
                .isInstanceOf(TaskValueException.class)
                .hasMessage("input count is null, expected a whole number");
        assertThatThrownBy(() -> call(compilation, "report", "{\"count\": 3}"))
                .hasMessage("input count is of type Long, expected a list");
        assertThatThrownBy(() -> call(compilation, "report", "{\"count\": [{\"n\": 3}]}"))
                .hasMessage("input file is null, expected a file");
        assertThatThrownBy(() -> call(compilation, "report", "{\"count\": [{\"n\": 3}], \"file\": [{}]}"))
                .hasMessage("input file.uri is missing, expected a value");
        assertThatThrownBy(() -> call(compilation, "score", "{\"more\": [{\"id\": \"a\"}], \"count\": [{\"n\": 1}]}"))
                .hasMessage("input more[0].id is of type String, expected a whole number");
        assertThatThrownBy(() -> call(compilation, "score", "{\"orders\": [{}], \"count\": [{\"n\": 1}]}"))
                .hasMessage("input orders[0].id is missing, expected a value");
        assertThatThrownBy(() -> call(compilation, "score", "{\"count\": [{\"n\": 1}]}"))
                .hasMessage("output score is Infinity, expected a finite number");
    }

    @Test
    void aNullForARequiredOutputOrForTheRecordIsLeftToTheHarness() {
        Compilation compilation = compileTasks(output, """
                public record Parts(Rows orders, @Nullable Long count, byte @Nullable [] file) {
                }

                @Task
                public static Parts split(Rows input) {
                    return input.isEmpty() ? null : new Parts(null, null, null);
                }
                """);

        assertThat(call(compilation, "split", "{}")).isNull();
        Map<?, ?> outputs = (Map<?, ?>) call(compilation, "split", "{\"input\": [{\"id\": 1}]}");
        assertThat(outputs.size()).isEqualTo(1);
        assertThat(outputs.containsKey("orders")).isTrue();
        assertThat(outputs.get("orders")).isNull();
    }

    @Test
    void refusesAnInputThatCannotBeOneOnItsParameter() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows first(long count) {
                    return Rows.empty();
                }

                @Task
                public static Rows bytes(Rows rows, @Input byte[] file) {
                    return rows;
                }

                @Task
                public static Rows unmarkedRows(Rows rows, Rows more) {
                    return rows;
                }

                @Task
                public static Rows unmarkedFile(Rows rows, Artifact file) {
                    return rows;
                }

                @Task
                public static Rows defaulted(Rows rows, @Input @Default("1") long count) {
                    return rows;
                }

                @Task
                public static Rows primitive(Rows rows, @Input @Nullable long count) {
                    return rows;
                }

                @Task
                public static Rows unsupported(Rows rows, @Input LocalTime at) {
                    return rows;
                }

                @Task
                public static Rows named(Rows rows, @Input long größe) {
                    return rows;
                }

                @Task
                public static Rows listed(List<Artifact> files) {
                    return Rows.empty();
                }
                """);

        assertThat(compilation.errors()).hasSize(9);
        assertThat(compilation.errors().get(0)).isEqualTo("@Task method Tasks.first input must be Rows or a List of a"
                + " record, or have @Input if it is one value or an Artifact, found long");
        assertThat(compilation.errors().get(1)).isEqualTo("@Task method Tasks.bytes input file is a byte[]; a file"
                + " from another node is an Artifact, which says where it is");
        assertThat(compilation.errors().get(2)).isEqualTo("@Task method Tasks.unmarkedRows parameter more is a"
                + " dev.brokoli.task.Rows, which comes from another node; mark it @Input");
        assertThat(compilation.errors().get(3)).isEqualTo("@Task method Tasks.unmarkedFile parameter file is a"
                + " dev.brokoli.task.Artifact, which comes from another node; mark it @Input");
        assertThat(compilation.errors().get(4)).isEqualTo("@Task method Tasks.defaulted has @Default on its input"
                + " count, which comes from another node; make it @Nullable if it may be missing");
        assertThat(compilation.errors().get(5)).startsWith("@Task method Tasks.primitive input count is a ")
                .endsWith(", which cannot be null; use its boxed type to make it nullable");
        assertThat(compilation.errors().get(6)).startsWith("@Task method Tasks.unsupported input at is a"
                + " java.time.LocalTime, which has no Brokoli type");
        assertThat(compilation.errors().get(7)).contains("has a name that is not a Brokoli identifier");
        assertThat(compilation.errors().get(8)).isEqualTo("@Task method Tasks.listed input is an Artifact, which only"
                + " an @Input parameter can be; return the content of a file as a byte[]");
        assertThat(compilation.errorLines().get(1)).contains("@Input byte[] file");
        assertThat(Files.exists(compilation.taskFilePath(TASKS))).isFalse();
    }

    @Test
    void refusesARecordThatCannotBeTheOutputsOnTheComponentThatCausesIt() {
        Compilation compilation = compileTasks(output, """
                public record Nothing() {
                }

                public record OnlyResult(long result) {
                }

                public record Generic<T>(List<T> rows) {
                }

                private record Hidden(long count) {
                }

                public record Where(
                        Artifact file) {
                }

                public record Times(
                        LocalTime at) {
                }

                public record Parts(long count) {
                }

                public record Archive(@Nullable byte[] file) {
                }

                @Task
                public static Nothing nothing(Rows input) {
                    return new Nothing();
                }

                @Task
                public static OnlyResult onlyResult(Rows input) {
                    return new OnlyResult(1);
                }

                @Task
                public static Generic<Parts> generic(Rows input) {
                    return null;
                }

                @Task
                public static Hidden hidden(Rows input) {
                    return null;
                }

                @Task
                public static Where where(Rows input) {
                    return null;
                }

                @Task
                public static Times times(Rows input) {
                    return null;
                }

                @Task
                public static @Nullable Parts nullable(Rows input) {
                    return null;
                }

                @Task
                public static Archive archive(Rows input) {
                    return null;
                }
                """);

        assertThat(compilation.errors()).hasSize(8);
        assertThat(compilation.errors().get(7)).isEqualTo("@Task method Tasks.archive output file has @Nullable on the"
                + " byte of a byte[], which cannot be null; write byte @Nullable [] to make the array nullable");
        assertThat(compilation.errors().get(0)).isEqualTo("@Task method Tasks.nothing returns record Nothing, which has"
                + " no components; give it one for each output");
        assertThat(compilation.errors().get(1)).isEqualTo("@Task method Tasks.onlyResult returns record OnlyResult,"
                + " whose only output is named result, as the output of a task that returns no record; give it another"
                + " name");
        assertThat(compilation.errors().get(2)).startsWith("@Task method Tasks.generic result is record"
                + " fixtures.Tasks.Generic, which has type parameters");
        assertThat(compilation.errors().get(3)).startsWith("@Task method Tasks.hidden result is fixtures.Tasks.Hidden,"
                + " which the generated task class in package fixtures cannot reach");
        assertThat(compilation.errors().get(4)).isEqualTo("@Task method Tasks.where output file is an Artifact, which"
                + " only an @Input parameter can be; return the content of a file as a byte[]");
        assertThat(compilation.errors().get(5)).startsWith("@Task method Tasks.times output at is a"
                + " java.time.LocalTime, which has no Brokoli type");
        assertThat(compilation.errors().get(6)).isEqualTo("@Task method Tasks.nullable has a @Nullable result; return"
                + " the record of its outputs, with null for a @Nullable component to leave that output out");
        assertThat(compilation.errorLines().get(4)).isEqualTo("Tasks.java: Artifact file) {");
        assertThat(compilation.errorLines().get(5)).isEqualTo("Tasks.java: LocalTime at) {");
    }

    @Test
    void aListOfARecordWithoutTheMarkIsStillAParameterOfTheRun() {
        Compilation compilation = compileTasks(output, """
                public record Rate(String currency, double rate) {
                }

                @Task
                public static Rows convert(Rows input, List<Rate> rates) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        assertThat(nodeInterface(compilation, "convert").isNull()).isTrue();
        assertThat(compilation.task(TASKS, "convert").at("/parameters/rates/type/kind").asString()).isEqualTo("array");
    }

    private static JsonNode pythonInterface(String nodeId) {
        try {
            for (JsonNode node : JSON.readTree(Files.readString(EXPECTED)).get("nodes")) {
                if (node.get("id").asString().equals(nodeId)) {
                    return node.get("interface");
                }
            }
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
        throw new AssertionError("no node " + nodeId);
    }

    private static JsonNode nodeInterface(Compilation compilation, String method) {
        return json(compilation.task(TASKS, method).get("interface").toString());
    }

    private static Object call(Compilation compilation, String method, String kwargs) {
        assertThat(compilation.errors()).isEmpty();
        return compilation.call(compilation.task(TASKS, method).get("entrypoint").asString(),
                JSON.readValue(kwargs, KWARGS));
    }

    private static JsonNode json(Object value) {
        return json(JSON.writeValueAsString(value));
    }

    private static JsonNode json(String text) {
        return JSON.readTree(text);
    }
}
