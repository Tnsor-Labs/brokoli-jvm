package dev.brokoli.task.processor;

import dev.brokoli.task.internal.TaskValueException;
import dev.brokoli.task.processor.TestCompiler.Compilation;
import dev.brokoli.task.processor.TestCompiler.Source;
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
    private static final Path REFERENCE =
            Path.of(System.getProperty("brokoli.python-reference", "../python-reference"));
    private static final Path TASK_PORTS = REFERENCE.resolve("expected/task_ports.ir.json");
    private static final Path TASK_RESULTS = REFERENCE.resolve("local/expected/task_results.ir.json");
    private static final Path TASK_FILES = REFERENCE.resolve("local/expected/task_files.ir.json");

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

    private static final String ALBUM = """
            public record Parts(@Nullable Map<String, byte[]> pages, long count) {
            }

            @Task
            public static Map<String, byte[]> pages(Rows input) {
                Map<String, byte[]> pages = new java.util.LinkedHashMap<>();
                input.forEach(row -> pages.put(row.getString("name"),
                        row.isNull("text") ? null : row.getString("text").getBytes()));
                return pages;
            }

            @Task
            public static Parts parts(Rows input) {
                return new Parts(input.isEmpty() ? null : pages(input), input.size());
            }

            @Task
            public static Rows album(@Input Map<String, Artifact> pages) {
                return Rows.copyOf(pages.entrySet().stream().map(page -> Row.of(Map.of("name", page.getKey(),
                        "type", page.getValue().mediaType(), "uri", page.getValue().uri()))).toList());
            }

            @Task
            public static String maybe(Rows rows, @Input @Nullable Map<String, Artifact> pages) {
                return String.valueOf(pages);
            }
            """;

    @TempDir
    Path output;

    @Test
    void aRecordGivesAnOutputForEachComponentWithItsKindAsThePythonSdkWritesIt() {
        Compilation compilation = compileTasks(output, SPLIT);

        assertThat(compilation.errors()).isEmpty();
        assertThat(nodeInterface(compilation, "split")).isEqualTo(pythonInterface(TASK_PORTS, "split_1"));
        assertThat(compilation.task(TASKS, "split").get("parameters")).isEmpty();
    }

    @Test
    void anInputForEachMarkedParameterIsNamedAfterItAsThePythonSdkWritesIt() {
        Compilation compilation = compileTasks(output, REPORT);

        assertThat(compilation.errors()).isEmpty();
        assertThat(nodeInterface(compilation, "report")).isEqualTo(pythonInterface(TASK_PORTS, "report_1"));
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
                + " record, or have @Input if it is one value, an Artifact or a Map<String, Artifact>, found long");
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
                + " an @Input can be, alone or in a Map<String, Artifact>; return the content of a file as a byte[]");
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
                + " whose only output is named result, as the output of a task that returns no record; return"
                + " that alone, or give it another name");
        assertThat(compilation.errors().get(2)).startsWith("@Task method Tasks.generic result is record"
                + " fixtures.Tasks.Generic, which has type parameters");
        assertThat(compilation.errors().get(3)).startsWith("@Task method Tasks.hidden result is fixtures.Tasks.Hidden,"
                + " which the generated task class in package fixtures cannot reach");
        assertThat(compilation.errors().get(4)).isEqualTo("@Task method Tasks.where output file is an Artifact, which"
                + " only an @Input can be, alone or in a Map<String, Artifact>; return the content of a file as a"
                + " byte[]");
        assertThat(compilation.errors().get(5)).startsWith("@Task method Tasks.times output at is a"
                + " java.time.LocalTime, which has no Brokoli type");
        assertThat(compilation.errors().get(6)).isEqualTo("@Task method Tasks.nullable has a @Nullable result; return"
                + " the record of its outputs, with null for a @Nullable component to leave that output out");
        assertThat(compilation.errorLines().get(4)).isEqualTo("Tasks.java: Artifact file) {");
        assertThat(compilation.errorLines().get(5)).isEqualTo("Tasks.java: LocalTime at) {");
    }

    @Test
    void aFileOrOneValueAsTheOnlyResultIsDeclaredAsThePythonSdkWritesIt() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static byte[] export(Rows input) {
                    return new byte[] {1, 2, 3};
                }

                @Task
                public static long total(Rows input) {
                    return input.size();
                }

                @Task
                public static String label(Rows input) {
                    return "three";
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        for (String method : List.of("export", "total", "label")) {
            assertThat(nodeInterface(compilation, method)).isEqualTo(pythonInterface(TASK_RESULTS, method + "_1"));
        }
        assertThat(call(compilation, "export", "{}")).isEqualTo(new byte[] {1, 2, 3});
        assertThat(call(compilation, "total", "{\"input\": [{\"id\": 1}]}")).isEqualTo(1L);
        assertThat(call(compilation, "label", "{}")).isEqualTo("three");
    }

    @Test
    void oneValueOfAnyTypeIsWrittenAsTheSameOutputOfARecord() {
        Compilation compilation = compileTasks(output, """
                public enum Tier { gold, silver }

                @Task
                public static Integer units(Rows input) {
                    return input.isEmpty() ? null : 3;
                }

                @Task
                public static BigDecimal price(Rows input) {
                    return new BigDecimal("12.50");
                }

                @Task
                public static Tier tier(Rows input) {
                    return Tier.silver;
                }

                @Task
                public static List<String> tags(Rows input) {
                    return List.of("a", "b");
                }

                @Task
                public static Map<String, Long> counts(Rows input) {
                    return Map.of("x", 1L);
                }

                @Task
                public static double ratio(Rows input) {
                    return input.size() / 0.0;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        assertThat(result(compilation, "units")).isEqualTo(json("""
                {"value": {"kind": "scalar", "type": {"kind": "int64", "minimum": "-2147483648",
                "maximum": "2147483647"}}}"""));
        assertThat(result(compilation, "tags")).isEqualTo(json("""
                {"value": {"kind": "scalar", "type": {"kind": "array", "items": {"kind": "string"}}}}"""));
        assertThat(result(compilation, "tier").at("/value/type/values")).isEqualTo(json("[\"gold\", \"silver\"]"));
        assertThat(call(compilation, "units", "{}")).isNull();
        assertThat(json(call(compilation, "price", "{}"))).isEqualTo(json("""
                {"$bptd": "decimal", "value": "12.50"}"""));
        assertThat(call(compilation, "tier", "{}")).isEqualTo("silver");
        assertThat(call(compilation, "tags", "{}")).isEqualTo(List.of("a", "b"));
        assertThat(call(compilation, "counts", "{}")).isEqualTo(Map.of("x", 1L));
        assertThatThrownBy(() -> call(compilation, "ratio", "{}")).isInstanceOf(TaskValueException.class)
                .hasMessage("result is NaN, expected a finite number");
    }

    @Test
    void declaresTheMediaTypeOfAFile() {
        Compilation compilation = compileTasks(output, """
                static final String CSV = "text/csv; charset=utf-8";

                public record Parts(@MediaType(CSV) byte[] archive, @MediaType("image/svg+xml") byte @Nullable [] logo,
                        byte[] other) {
                }

                @Task
                @MediaType("application/vnd.ms-excel; name=\\"a b\\";v=1")
                public static byte[] sheet(Rows input) {
                    return new byte[0];
                }

                @Task
                public static Parts split(Rows input) {
                    return null;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        assertThat(result(compilation, "sheet")).isEqualTo(json("""
                {"value": {"kind": "artifact", "media_types": ["application/vnd.ms-excel; name=\\"a b\\";v=1"]}}"""));
        assertThat(nodeInterface(compilation, "split").get("outputs")).isEqualTo(json("""
                {"archive": {"value": {"kind": "artifact", "media_types": ["text/csv; charset=utf-8"]}},
                "logo": {"value": {"kind": "artifact", "media_types": ["image/svg+xml"]}, "cardinality": "optional"},
                "other": {"value": {"kind": "artifact"}}}"""));
        assertThat(CoreSchema.interfaceErrors(nodeInterface(compilation, "sheet"))).isEmpty();
        assertThat(CoreSchema.interfaceErrors(nodeInterface(compilation, "split"))).isEmpty();
    }

    @Test
    void readsTheMediaTypeOfAComponentWhoseAccessorIsWrittenOut() {
        Compilation compilation = compileTasks(output, """
                public record Parts(@MediaType("text/csv") byte[] archive, byte[] logo) {

                    public byte[] archive() {
                        return archive.clone();
                    }

                    @MediaType("image/png")
                    public byte[] logo() {
                        return logo.clone();
                    }
                }

                @Task
                public static Parts split(Rows input) {
                    return null;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        assertThat(nodeInterface(compilation, "split").get("outputs")).isEqualTo(json("""
                {"archive": {"value": {"kind": "artifact", "media_types": ["text/csv"]}},
                "logo": {"value": {"kind": "artifact", "media_types": ["image/png"]}}}"""));
    }

    @Test
    void readsTheMediaTypeFromARecordOnTheClasspath() {
        Path library = output.resolve("library");
        assertThat(TestCompiler.compile(library, Source.of("files.Parts", """
                package files;

                import dev.brokoli.task.MediaType;

                public record Parts(@MediaType("text/csv") byte[] archive, long count) {
                }
                """)).errors()).isEmpty();

        Compilation compilation = TestCompiler.compile(output, List.of(library), List.of(), Source.of(TASKS, """
                package fixtures;

                import dev.brokoli.task.Rows;
                import dev.brokoli.task.Task;

                public final class Tasks {

                    @Task
                    public static files.Parts split(Rows input) {
                        return null;
                    }
                }
                """));

        assertThat(compilation.errors()).isEmpty();
        assertThat(nodeInterface(compilation, "split").at("/outputs/archive/value/media_types"))
                .isEqualTo(json("[\"text/csv\"]"));
    }

    @Test
    void refusesAMediaTypeThatIsNotOneOrIsNotOnAFile() {
        Compilation compilation = compileTasks(output, """
                public record Parts(
                        @MediaType("csv") byte[] archive) {
                }

                public record Counts(
                        @MediaType("text/csv") long count) {
                }

                public record Line(
                        @MediaType("image/png") byte[] picture) {
                }

                @Task
                @MediaType("")
                public static byte[] blank(Rows input) {
                    return null;
                }

                @Task
                @MediaType(" text/csv")
                public static byte[] spaced(Rows input) {
                    return null;
                }

                @Task
                @MediaType("text/*")
                public static byte[] any(Rows input) {
                    return null;
                }

                @Task
                @MediaType("text/csv")
                public static Rows rows(Rows input) {
                    return input;
                }

                @Task
                @MediaType("text/csv")
                public static String text(Rows input) {
                    return "";
                }

                @Task
                @MediaType("text/csv")
                public static Parts method(Rows input) {
                    return null;
                }

                @Task
                public static Parts component(Rows input) {
                    return null;
                }

                @Task
                public static Counts value(Rows input) {
                    return null;
                }

                @Task
                public static List<Line> column(Rows input) {
                    return null;
                }
                """);

        assertThat(compilation.errors()).containsExactly(
                "@Task method Tasks.blank result has @MediaType(\"\"), which is not a media type; write a type and a"
                        + " subtype, such as \"application/pdf\"",
                "@Task method Tasks.spaced result has @MediaType(\" text/csv\"), which is not a media type; write a"
                        + " type and a subtype, such as \"application/pdf\"",
                "@Task method Tasks.any result has @MediaType(\"text/*\"), which is not a media type; write a type and"
                        + " a subtype, such as \"application/pdf\"",
                "@Task method Tasks.rows result has @MediaType, but it is a dev.brokoli.task.Rows; only a file, which"
                        + " is a byte[], and a Map of files have a media type",
                "@Task method Tasks.text result has @MediaType, but it is a java.lang.String; only a file, which is a"
                        + " byte[], and a Map of files have a media type",
                "@Task method Tasks.method has @MediaType, but it returns a record; put it on the byte[] component"
                        + " that is the file",
                "@Task method Tasks.component output archive has @MediaType(\"csv\"), which is not a media type; write"
                        + " a type and a subtype, such as \"application/pdf\"",
                "@Task method Tasks.value output count has @MediaType, but it is a long; only a file, which is a"
                        + " byte[], and a Map of files have a media type",
                "@Task method Tasks.column result.picture has @MediaType, which is only for a file that a task"
                        + " returns; here the component is a part of a row or of a value");
        assertThat(compilation.errorLines().get(6)).isEqualTo(
                "Tasks.java: @MediaType(\"csv\") byte[] archive) {");
    }

    @Test
    void refusesAResultThatCannotBeOne() {
        Compilation compilation = compileTasks(output, """
                public record Files(
                        Map<String, byte @Nullable []> pages) {
                }

                @Task
                public static @Nullable Long nullable(Rows input) {
                    return null;
                }

                @Task
                public static byte @Nullable [] nullableFile(Rows input) {
                    return null;
                }

                @Task
                public static @Nullable byte[] nullableByte(Rows input) {
                    return null;
                }

                @Task
                public static Artifact artifact(Rows input) {
                    return null;
                }

                @Task
                public static @Nullable Map<String, byte[]> pages(Rows input) {
                    return null;
                }

                @Task
                public static Files files(Rows input) {
                    return null;
                }

                @Task
                public static List<Row> listed(Rows input) {
                    return null;
                }
                """);

        assertThat(compilation.errors()).hasSize(7);
        assertThat(compilation.errors().get(0)).isEqualTo("@Task method Tasks.nullable has a @Nullable result; return"
                + " a record with a @Nullable component for an output that may be left out");
        assertThat(compilation.errors().get(1)).isEqualTo(
                compilation.errors().get(0).replace("nullable", "nullableFile"));
        assertThat(compilation.errors().get(2)).isEqualTo("@Task method Tasks.nullableByte result has @Nullable on the"
                + " byte of a byte[], which cannot be null; write byte @Nullable [] to make the array nullable");
        assertThat(compilation.errors().get(3)).isEqualTo("@Task method Tasks.artifact result is an Artifact, which"
                + " only an @Input can be, alone or in a Map<String, Artifact>; return the content of a file as a"
                + " byte[]");
        assertThat(compilation.errors().get(4)).isEqualTo("@Task method Tasks.pages has a @Nullable result; return"
                + " an empty Map instead of null");
        assertThat(compilation.errors().get(5)).isEqualTo("@Task method Tasks.files output pages is a Map with"
                + " @Nullable files; a file that is not there has no entry in the Map, so remove the annotation");
        assertThat(compilation.errors().get(6)).startsWith("@Task method Tasks.listed result[] is a"
                + " dev.brokoli.task.Row, which has no Brokoli type; use ")
                .endsWith("; for rows, return Rows or a List of a record");
    }

    @Test
    void aMapOfFilesIsDeclaredAsTheCollectionThePythonSdkWrites() {
        Compilation compilation = compileTasks(output, """
                public record Parts(Map<String, byte[]> receipts, long count) {
                }

                public record Typed(@MediaType("image/png") Map<String, byte[]> logos,
                        @Nullable Map<String, byte[]> drafts) {
                }

                @Task
                @MediaType("text/csv")
                public static Map<String, byte[]> pages(Rows input) {
                    return Map.of();
                }

                @Task
                public static Parts parts(Rows input) {
                    return null;
                }

                @Task
                public static Typed typed(Rows input) {
                    return null;
                }

                @Task
                public static Rows album(@Input Map<String, Artifact> pages) {
                    return Rows.empty();
                }

                @Task
                public static Rows check(@Input Map<String, Artifact> receipts, @Input long count) {
                    return Rows.empty();
                }

                @Task
                public static Rows maybe(Rows rows, @Input @Nullable Map<String, Artifact> pages) {
                    return rows;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        for (String method : List.of("pages", "parts", "album", "check")) {
            assertThat(nodeInterface(compilation, method)).as(method)
                    .isEqualTo(pythonInterface(TASK_FILES, method + "_1"));
        }
        assertThat(nodeInterface(compilation, "typed").at("/outputs/logos/value/items"))
                .isEqualTo(json("{\"kind\": \"artifact\", \"media_types\": [\"image/png\"]}"));
        assertThat(nodeInterface(compilation, "typed").at("/outputs/drafts/cardinality").asString())
                .isEqualTo("optional");
        assertThat(nodeInterface(compilation, "maybe").at("/inputs/pages/cardinality").asString())
                .isEqualTo("optional");
    }

    @Test
    void aTaskReturnsFilesByNameAndReadsThemByNameInTheirOrder() {
        Compilation compilation = compileTasks(output, ALBUM);

        Map<?, ?> pages = (Map<?, ?>) call(compilation, "pages", """
                {"input": [{"name": "b", "text": "2"}, {"name": "a", "text": "11"}]}""");
        Map<?, ?> parts = (Map<?, ?>) call(compilation, "parts", """
                {"input": [{"name": "b", "text": "2"}]}""");

        assertThat(List.copyOf(pages.keySet())).isEqualTo(List.of("b", "a"));
        assertThat(pages.get("a")).isEqualTo(new byte[] {'1', '1'});
        assertThat(((Map<?, ?>) parts.get("pages")).get("b")).isEqualTo(new byte[] {'2'});
        assertThat(((Map<?, ?>) call(compilation, "parts", "{}")).containsKey("pages")).isFalse();
        assertThat(json(call(compilation, "album", """
                {"input": [
                {"item_key": "b", "uri": "blob://2", "media_type": "text/csv", "size_bytes": 1, "checksum": "x"},
                {"item_key": "a", "uri": "blob://1", "media_type": "text/csv", "size_bytes": 2, "checksum": "y"}]}""")))
                .isEqualTo(json("""
                [{"name": "b", "type": "text/csv", "uri": "blob://2"},
                {"name": "a", "type": "text/csv", "uri": "blob://1"}]"""));
    }

    @Test
    void noFilesAreAnEmptyMapAndAnInputWithNoEdgeIsNull() {
        Compilation compilation = compileTasks(output, ALBUM);

        assertThat(call(compilation, "pages", "{}")).isEqualTo(Map.of());
        assertThat(call(compilation, "album", "{}")).isEqualTo(List.of());
        assertThat(call(compilation, "album", "{\"input\": []}")).isEqualTo(List.of());
        assertThat(call(compilation, "maybe", "{\"pages\": []}")).isEqualTo("{}");
        assertThat(call(compilation, "maybe", "{}")).isEqualTo("null");
    }

    @Test
    void refusesAFileWithNoContentAndTwoFilesWithTheSameName() {
        Compilation compilation = compileTasks(output, ALBUM);
        String file = """
                {"item_key": "one", "uri": "blob://1", "media_type": "text/csv", "size_bytes": 1, "checksum": "x"}""";

        assertThatThrownBy(() -> call(compilation, "pages", """
                {"input": [{"name": "a", "text": null}]}"""))
                .isInstanceOf(TaskValueException.class)
                .hasMessage("result[\"a\"] is null, expected the content of a file");
        assertThatThrownBy(() -> call(compilation, "album", "{\"input\": [" + file + ", " + file + "]}"))
                .hasMessage("input[1] is a second file with the name \"one\", expected a name of its own for each"
                        + " file");
        assertThatThrownBy(() -> call(compilation, "maybe", "{\"pages\": [" + file + ", {\"uri\": \"blob://2\"}]}"))
                .hasMessage("input pages[1].item_key is missing, expected a value");
        assertThatThrownBy(() -> call(compilation, "album", "{\"input\": {}}"))
                .hasMessage("input is of type LinkedHashMap, expected a list");
    }

    @Test
    void refusesSeveralRowsForOneValueAndForOneFile() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static long count(@Input long count) {
                    return count;
                }

                @Task
                public static Rows report(Rows rows, @Input @Nullable Artifact file) {
                    return rows;
                }
                """);
        String file = FILE.substring(1, FILE.length() - 1);

        assertThat(call(compilation, "count", "{\"input\": [{\"result\": 1}]}")).isEqualTo(1L);
        assertThatThrownBy(() -> call(compilation, "count", "{\"input\": [{\"result\": 1}, {\"result\": 2}]}"))
                .hasMessage("input is 2 values, expected one value: a node that runs once per item gives"
                        + " one for each item");
        assertThatThrownBy(() -> call(compilation, "report", "{\"file\": [" + file + ", " + file + ", " + file + "]}"))
                .hasMessage("input file is 3 files, expected one file: a node that runs once per item"
                        + " gives one for each item");
    }

    @Test
    void refusesAMapOfFilesThatCannotBeOneOnItsParameterOrMethod() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows content(Rows rows, @Input Map<String, byte[]> files) {
                    return rows;
                }

                @Task
                public static Rows unmarked(Rows rows, Map<String, Artifact> files) {
                    return rows;
                }

                @Task
                public static Rows first(Map<String, Artifact> files) {
                    return Rows.empty();
                }

                @Task
                public static Rows only(@Input @Nullable Map<String, Artifact> files) {
                    return Rows.empty();
                }

                @Task
                public static Rows maybeFiles(@Input Map<String, @Nullable Artifact> files) {
                    return Rows.empty();
                }

                @Task
                public static Rows numbered(@Input Map<Long, Artifact> files) {
                    return Rows.empty();
                }

                @Task
                public static Map<Long, byte[]> keyed(Rows rows) {
                    return null;
                }

                @Task
                public static Map<String, @Nullable byte[]> maybeContent(Rows rows) {
                    return null;
                }

                @Task
                public static Map<String, Artifact> artifacts(Rows rows) {
                    return null;
                }

                @Task
                @MediaType("csv")
                public static Map<String, byte[]> typed(Rows rows) {
                    return null;
                }
                """);

        assertThat(compilation.errors()).hasSize(10);
        assertThat(compilation.errors().get(0)).isEqualTo("@Task method Tasks.content input files is a Map of byte[];"
                + " files from another node are a Map<String, Artifact>, which says where each one is");
        assertThat(compilation.errors().get(1)).startsWith("@Task method Tasks.unmarked parameter files is a ")
                .endsWith(", which comes from another node; mark it @Input");
        assertThat(compilation.errors().get(2)).contains("or have @Input if it is one value, an Artifact or a"
                + " Map<String, Artifact>, found java.util.Map<");
        assertThat(compilation.errors().get(3)).isEqualTo("@Task method Tasks.only has a @Nullable input Map of files,"
                + " which is never null: with no files the task gets an empty Map");
        assertThat(compilation.errors().get(4)).isEqualTo("@Task method Tasks.maybeFiles input is a Map with @Nullable"
                + " files; a file that is not there has no entry in the Map, so remove the annotation");
        assertThat(compilation.errors().get(5)).isEqualTo("@Task method Tasks.numbered input is a Map with"
                + " java.lang.Long keys; a Brokoli map has String keys");
        assertThat(compilation.errors().get(6)).isEqualTo("@Task method Tasks.keyed result is a Map with"
                + " java.lang.Long keys; a Brokoli map has String keys");
        assertThat(compilation.errors().get(7)).isEqualTo("@Task method Tasks.maybeContent result is a Map with"
                + " @Nullable files; a file that is not there has no entry in the Map, so remove the annotation");
        assertThat(compilation.errors().get(8)).isEqualTo("@Task method Tasks.artifacts result{} is an Artifact, which"
                + " only an @Input can be, alone or in a Map<String, Artifact>; return the content of a file as a"
                + " byte[]");
        assertThat(compilation.errors().get(9)).startsWith("@Task method Tasks.typed result has @MediaType(\"csv\"),"
                + " which is not a media type");
        assertThat(compilation.errorLines().get(0)).contains("@Input Map<String, byte[]> files");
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

    private static JsonNode pythonInterface(Path expected, String nodeId) {
        try {
            for (JsonNode node : JSON.readTree(Files.readString(expected)).get("nodes")) {
                if (node.get("id").asString().equals(nodeId)) {
                    return node.get("interface");
                }
            }
        } catch (IOException unreadable) {
            throw new UncheckedIOException(unreadable);
        }
        throw new AssertionError("no node " + nodeId);
    }

    private static JsonNode result(Compilation compilation, String method) {
        return nodeInterface(compilation, method).at("/outputs/result");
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
