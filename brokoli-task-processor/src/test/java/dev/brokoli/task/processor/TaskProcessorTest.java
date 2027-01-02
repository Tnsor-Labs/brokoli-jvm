package dev.brokoli.task.processor;

import dev.brokoli.task.processor.TestCompiler.Compilation;
import dev.brokoli.task.processor.TestCompiler.Source;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import tools.jackson.databind.JsonNode;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static dev.brokoli.task.processor.Fixtures.TASKS;
import static dev.brokoli.task.processor.Fixtures.compileTasks;
import static dev.brokoli.task.processor.Fixtures.compileUnit;
import static org.assertj.core.api.Assertions.assertThat;

class TaskProcessorTest {

    private static final Source TOP_LEVEL_INNER = Source.of("fixtures.Tasks_Inner", """
            package fixtures;

            import dev.brokoli.task.Rows;
            import dev.brokoli.task.Task;

            public final class Tasks_Inner {

                @Task
                public static Rows run(Rows input) {
                    return input;
                }
            }
            """);

    private static final String INNER_CLASH = "@Task classes fixtures.Tasks.Inner and fixtures.Tasks_Inner both give "
            + "the generated class fixtures.Tasks_Inner_BrokoliTasks, because a nested class is flattened with _; "
            + "rename one of them";

    private static final Source GENERATED_CONSTANTS = Source.of("fixtures.generated.Constants", """
            package fixtures.generated;

            public final class Constants {

                public static final String DAILY = "Daily";
                public static final String HALF = "0.5";
            }
            """);

    @TempDir
    Path output;

    @Test
    void writesOneTaskFileForTheClassWithEachTaskInDeclarationOrder() {
        Compilation compilation = compileTasks(output, """
                @Task(name = "Daily Rollup")
                public static Rows rollup(Rows input, @Default("0.5") double threshold) {
                    return input;
                }

                @Task
                public static Rows cleanOrders(Rows input) {
                    return input;
                }

                public static Rows notATask(Rows input) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        JsonNode file = compilation.taskFile(TASKS);
        assertThat(file.get("format").asString()).isEqualTo("brokoli.jvm-tasks/v1");
        assertThat(file.get("class").asString()).isEqualTo(TASKS);
        assertThat(file.get("tasks")).hasSize(2);
        assertThat(file.get("tasks").get(0).get("method").asString()).isEqualTo("rollup");
        assertThat(file.get("tasks").get(0).get("name").asString()).isEqualTo("Daily Rollup");
        assertThat(file.get("tasks").get(1).get("method").asString()).isEqualTo("cleanOrders");
        assertThat(file.get("tasks").get(1).get("name").asString()).isEqualTo("Clean Orders");
        assertThat(file.get("tasks").get(1).get("interface").isNull()).isTrue();
    }

    @Test
    void writesTheEffectsOfEachTaskInTheWordsOfTheBundle() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows undeclared(Rows input) {
                    return input;
                }

                @Task(effects = Effects.PURE)
                public static Rows pure(Rows input) {
                    return input;
                }

                @Task(effects = Effects.IDEMPOTENT_WITH_KEY)
                public static Rows charge(Rows input) {
                    return input;
                }

                @Task(effects = Effects.NON_IDEMPOTENT)
                public static Rows send(Rows input) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        assertThat(compilation.task(TASKS, "undeclared").get("effects").asString()).isEqualTo("pure");
        assertThat(compilation.task(TASKS, "pure").get("effects").asString()).isEqualTo("pure");
        assertThat(compilation.task(TASKS, "charge").get("effects").asString()).isEqualTo("idempotent_with_key");
        assertThat(compilation.task(TASKS, "send").get("effects").asString()).isEqualTo("non_idempotent");
    }

    @Test
    void leavesEffectsThatDoNotExistToTheCompiler() {
        Compilation compilation = compileTasks(output, """
                @Task(effects = Effects.ONCE)
                public static Rows send(Rows input) {
                    return input;
                }
                """);

        assertThat(compilation.errorLines()).containsExactly("Tasks.java: @Task(effects = Effects.ONCE)");
    }

    @Test
    void aClassWithoutTasksGetsNoTaskFile() {
        Compilation compilation = compileTasks(output, """
                public static Rows notATask(Rows input) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        assertThat(Files.exists(compilation.taskFilePath(TASKS))).isFalse();
    }

    @Test
    void aPublicStaticNestedClassIsReachableAndItsFileUsesTheBinaryName() {
        Compilation compilation = compileUnit(output, TASKS, """
                public final class Tasks {

                    public static final class Inner {

                        @Task
                        public static Rows run(Rows input) {
                            return input;
                        }
                    }
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        assertThat(compilation.taskFile("fixtures.Tasks$Inner").get("tasks")).hasSize(1);
    }

    @Test
    void refusesAMethodThatIsNotPublicStaticAndWritesNoFile() {
        Compilation compilation = compileTasks(output, """
                @Task
                public Rows instance(Rows input) {
                    return input;
                }

                @Task
                static Rows packagePrivate(Rows input) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).containsExactly(
                "@Task method Tasks.instance must be public static",
                "@Task method Tasks.packagePrivate must be public static");
        assertThat(Files.exists(compilation.taskFilePath(TASKS))).isFalse();
    }

    @Test
    void refusesATaskInAClassTheHarnessCannotReach() {
        Compilation hidden = compileUnit(output, TASKS, """
                public final class Tasks {

                    static final class Hidden {

                        @Task
                        public static Rows run(Rows input) {
                            return input;
                        }
                    }

                    public final class Inner {

                        @Task
                        public static Rows run(Rows input) {
                            return input;
                        }
                    }
                }
                """);

        assertThat(hidden.errors()).containsExactlyInAnyOrder(
                "@Task method Hidden.run is in fixtures.Tasks.Hidden, which must be a public top-level class "
                        + "or a public static nested class",
                "@Task method Inner.run is in fixtures.Tasks.Inner, which must be a public top-level class "
                        + "or a public static nested class");
    }

    @Test
    void refusesTypeParameters() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static <T> Rows generic(Rows input) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).containsExactly("@Task method Tasks.generic must not declare type parameters");
    }

    @Test
    void refusesATaskWithoutInputRows() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows nothing() {
                    return Rows.empty();
                }
                """);

        assertThat(compilation.errors()).containsExactly(
                "@Task method Tasks.nothing must take its input rows as its first parameter: Rows, or a List of a record");
    }

    @Test
    void refusesAnInputThatIsNotRowsAndAResultWithNoType() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows texts(List<String> input) {
                    return Rows.empty();
                }

                @Task
                public static void nothingBack(Rows input) {
                }

                @Task
                public static List<Map<String, Object>> maps(Rows input) {
                    return List.of();
                }
                """);

        assertThat(compilation.errors()).containsExactly(
                "@Task method Tasks.texts input must be Rows or a List of a record, or have @Input if it is one "
                        + "value, an Artifact or a Map<String, Artifact>, found java.util.List<java.lang.String>",
                "@Task method Tasks.nothingBack result must be Rows or a List of a record, a byte[] for a file, a "
                        + "Map<String, byte[]> for several files, one value, or a record with a component for each "
                        + "output, found void",
                "@Task method Tasks.maps result[]{} is a java.lang.Object, which has no Brokoli type; use long, int, "
                        + "double, float, boolean (or their boxed types), String, BigDecimal, LocalDate, Instant, "
                        + "Duration, byte[], an enum, a record, List<T> or Map<String, T>; for rows, return Rows or a "
                        + "List of a record");
    }

    @Test
    void refusesNullableInputRowsAndANullableResultButNotNullableRows() {
        Compilation compilation = compileTasks(output, """
                public record Order(String id) {
                }

                @Task
                public static Rows typeUse(@Nullable Rows input) {
                    return Rows.empty();
                }

                @Task
                public static Rows declared(@fixtures.other.Nullable List<Order> input) {
                    return Rows.empty();
                }

                @Task
                public static @Nullable Rows result(Rows input) {
                    return input;
                }

                @Task
                @fixtures.other.Nullable
                public static List<Order> declaredResult(Rows input) {
                    return List.of();
                }

                @Task
                public static List<@Nullable Order> rows(List<@Nullable Order> input) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).containsExactly(
                "@Task method Tasks.typeUse has @Nullable input rows, which are never null: with no upstream rows "
                        + "the task gets empty rows",
                "@Task method Tasks.declared has @Nullable input rows, which are never null: with no upstream rows "
                        + "the task gets empty rows",
                "@Task method Tasks.result has a @Nullable result; return an empty list or Rows.empty() instead of "
                        + "null",
                "@Task method Tasks.declaredResult has a @Nullable result; return an empty list or Rows.empty() "
                        + "instead of null");
        assertThat(Files.exists(compilation.taskFilePath(TASKS))).isFalse();
    }

    @Test
    void refusesADefaultOnTheInputRows() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows run(@Default("x") Rows input) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).containsExactly(
                "@Task method Tasks.run has @Default on its input rows, which always come from the upstream node");
    }

    @Test
    void refusesAParameterNamedLikeTheInputRows() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows run(Rows rows, String input) {
                    return rows;
                }
                """);

        assertThat(compilation.errors()).containsExactly(
                "@Task method Tasks.run parameter input is named like the input rows, which the harness "
                        + "passes under 'input'; rename it");
    }

    @Test
    void refusesTwoTasksWithTheSameMethodName() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows run(Rows input) {
                    return input;
                }

                @Task
                public static Rows run(Rows input, String region) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).containsExactly(
                "@Task method Tasks.run is declared twice; the harness finds a task by its method name, so each "
                        + "must be unique");
    }

    @Test
    void refusesANestedAndATopLevelClassThatGiveTheSameGeneratedClassWithOneErrorNamingBoth() {
        Compilation compilation = compileUnit(output, TASKS, """
                public final class Tasks {

                    public static final class Inner {

                        @Task
                        public static Rows run(Rows input) {
                            return input;
                        }
                    }
                }
                """, TOP_LEVEL_INNER);

        assertThat(compilation.errors()).containsExactly(INNER_CLASH);
        assertThat(Files.exists(compilation.taskFilePath("fixtures.Tasks$Inner"))).isTrue();
        assertThat(Files.exists(compilation.taskFilePath("fixtures.Tasks_Inner"))).isFalse();
    }

    @Test
    void refusesTheClashWhenTheTopLevelClassIsGeneratedInALaterRound() {
        Compilation compilation = compileTasks(output, """
                public static final class Inner {

                    @Task
                    public static Rows run(Rows input) {
                        return input;
                    }
                }
                """, List.of(new SourceGenerator(TOP_LEVEL_INNER)));

        assertThat(compilation.errors()).containsExactly(INNER_CLASH);
        assertThat(Files.exists(compilation.taskFilePath("fixtures.Tasks_Inner"))).isFalse();
    }

    @Test
    void refusesABlankNameButAcceptsAnEmptyOneAsTheMethodName() {
        Compilation compilation = compileTasks(output, """
                @Task(name = "  ")
                public static Rows blank(Rows input) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).containsExactly(
                "@Task method Tasks.blank has a blank @Task name; leave it out to use the method name");
    }

    @Test
    void readsATaskWhoseRecordAnotherProcessorGeneratesInTheNextRound() {
        Source order = Source.of("fixtures.generated.Order", """
                package fixtures.generated;

                public record Order(String id, long quantity) {
                }
                """);

        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows run(List<fixtures.generated.Order> input) {
                    return Rows.empty();
                }
                """, List.of(new SourceGenerator(order)));

        assertThat(compilation.errors()).isEmpty();
        assertThat(compilation.task(TASKS, "run").get("interface").get("inputs").get("input").get("value")
                .get("row").get("fields")).isEqualTo(TestCompiler.JSON.readTree("""
                [
                    {"name": "id", "type": {"kind": "string"}, "required": true},
                    {"name": "quantity", "type": {"kind": "int64"}, "required": true}
                ]"""));
    }

    @Test
    void readsANameWhoseConstantAnotherProcessorGeneratesInTheNextRound() {
        Compilation compilation = compileTasks(output, """
                @Task(name = fixtures.generated.Constants.DAILY)
                public static Rows named(Rows input) {
                    return input;
                }

                @Task(name = fixtures.generated.Constants.DAILY + " Rollup")
                public static Rows partlyNamed(Rows input) {
                    return input;
                }
                """, List.of(new SourceGenerator(GENERATED_CONSTANTS)));

        assertThat(compilation.errors()).isEmpty();
        assertThat(compilation.task(TASKS, "named").get("name").asString()).isEqualTo("Daily");
        assertThat(compilation.task(TASKS, "partlyNamed").get("name").asString()).isEqualTo("Daily Rollup");
    }

    @Test
    void readsADefaultWhoseConstantAnotherProcessorGeneratesInTheNextRound() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows run(Rows input, @Default(fixtures.generated.Constants.HALF) double threshold) {
                    return input;
                }
                """, List.of(new SourceGenerator(GENERATED_CONSTANTS)));

        assertThat(compilation.errors()).isEmpty();
        assertThat(compilation.task(TASKS, "run").get("parameters")).isEqualTo(TestCompiler.JSON.readTree("""
                {"threshold": {"type": {"kind": "float64"}, "required": false, "default": 0.5}}"""));
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "@Task(name = Missing.DAILY) public static Rows run(Rows input) { return input; }",
            "@Task(name = \"The \" + Missing.DAILY) public static Rows run(Rows input) { return input; }",
            "@Task(name = Effects.MISSING) public static Rows run(Rows input) { return input; }",
            "@Task public static Rows run(Rows input, @Default(Missing.HALF) double x) { return input; }",
            "@Task public static Rows run(Rows input, @Default(Missing.HALF) String x) { return input; }"})
    void leavesAMissingConstantToJavacAndWritesNoFile(String task) {
        Compilation compilation = compileTasks(output, task);

        assertThat(compilation.errors()).singleElement().asString().startsWith("cannot find symbol");
        assertThat(Files.exists(compilation.taskFilePath(TASKS))).isFalse();
    }

    @Test
    void takesANameThatReadsLikeJavacsMarkForAnError() {
        Compilation compilation = compileTasks(output, """
                @Task(name = "<error>")
                public static Rows run(Rows input) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        assertThat(compilation.task(TASKS, "run").get("name").asString()).isEqualTo("<error>");
    }

    @Test
    void leavesAMissingTypeToJavacAndWritesNoFile() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows parameter(Rows input, Missing missing) {
                    return input;
                }

                @Task
                public static Rows nested(List<Missing> input, Map<String, List<Missing>> byKey) {
                    return Rows.empty();
                }
                """);

        assertThat(compilation.errors()).isNotEmpty().allSatisfy(error -> assertThat(error)
                .startsWith("cannot find symbol"));
        assertThat(Files.exists(compilation.taskFilePath(TASKS))).isFalse();
    }

    @Test
    void keepsTheSpacesAroundATaskNameAsThePythonSdkDoes() {
        Compilation compilation = compileTasks(output, """
                @Task(name = "  Daily Rollup ")
                public static Rows run(Rows input) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        assertThat(compilation.task(TASKS, "run").get("name").asString()).isEqualTo("  Daily Rollup ");
    }

    @Test
    void refusesATaskNameWithAnUnpairedSurrogate() {
        Compilation compilation = compileTasks(output, """
                @Task(name = "Rollup \\uDE00")
                public static Rows run(Rows input) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).containsExactly(
                "@Task method Tasks.run has a @Task name with an unpaired surrogate at index 7; Brokoli text "
                        + "must be valid Unicode");
    }

    @Test
    void leavesTaskAndDefaultUnclaimedSoAnotherProcessorStillSeesThem() {
        AnnotationRecorder later = new AnnotationRecorder();

        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows run(Rows input, @Default("eu") String region) {
                    return input;
                }
                """, List.of(later));

        assertThat(compilation.errors()).isEmpty();
        assertThat(later.seen()).contains("dev.brokoli.task.Task", "dev.brokoli.task.Default");
    }

    @Test
    void theOnlyWarningATaskGetsUnderXlintAllIsJavacsUnclaimedAnnotationsWarning() {
        Compilation compilation = compileTasks(output, """
                @Task
                public static Rows run(Rows input, @Default("eu") String region) {
                    return input;
                }
                """);

        assertThat(compilation.errors()).isEmpty();
        assertThat(compilation.warningCodes()).containsExactly("compiler.warn.proc.annotations.without.processors");
    }

    @Test
    void anInvalidTaskStopsOnlyItsOwnClassFile() {
        Compilation compilation = compileUnit(output, TASKS, """
                public final class Tasks {

                    public static final class Good {

                        @Task
                        public static Rows run(Rows input) {
                            return input;
                        }
                    }

                    public static final class Bad {

                        @Task
                        public Rows run(Rows input) {
                            return input;
                        }
                    }
                }
                """);

        assertThat(compilation.errors()).containsExactly("@Task method Bad.run must be public static");
        assertThat(Files.exists(compilation.taskFilePath("fixtures.Tasks$Good"))).isTrue();
        assertThat(Files.exists(compilation.taskFilePath("fixtures.Tasks$Bad"))).isFalse();
    }
}
