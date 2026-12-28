package dev.brokoli.task.processor;

import dev.brokoli.task.processor.TestCompiler.Compilation;
import dev.brokoli.task.processor.TestCompiler.Source;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class RecordFieldErrorTest {

    private static final Source SHIFT = Source.of("fixtures.shifts.Shift", """
            package fixtures.shifts;

            import java.time.LocalTime;
            import java.util.List;

            public record Shift(
                    String name,
                    List<LocalTime> starts,
                    long seats) {
            }
            """);
    private static final Source TEAM = Source.of("fixtures.Team", """
            package fixtures;

            import fixtures.shifts.Shift;

            public record Team(
                    String lead,
                    Shift shift) {
            }
            """);
    private static final String SHIFT_LINE = "Shift.java: List<LocalTime> starts,";

    @TempDir
    Path output;

    @Test
    void isOnTheFieldOfARecordCompiledWithTheTask() {
        Compilation compilation = TestCompiler.compile(output, task("fixtures.shifts.Shift shift"), SHIFT);

        assertThat(compilation.errors()).singleElement().asString()
                .startsWith("@Task method Tasks.run parameter shift.starts[] is a java.time.LocalTime");
        assertThat(compilation.errorLines()).containsExactly(SHIFT_LINE);
    }

    @Test
    void isOnTheParameterWhenTheRecordIsOnTheClasspath() {
        Compilation compilation = TestCompiler.compile(output, List.of(library(SHIFT)), List.of(),
                task("fixtures.shifts.Shift shift"));

        assertThat(compilation.errors()).singleElement().asString()
                .startsWith("@Task method Tasks.run parameter shift.starts[] is a java.time.LocalTime");
        assertThat(compilation.errorLines()).containsExactly("Tasks.java: fixtures.shifts.Shift shift) {");
    }

    @Test
    void isOnTheInnermostField() {
        Compilation compilation = TestCompiler.compile(output, task("List<Team> teams"), TEAM, SHIFT);

        assertThat(compilation.errors()).singleElement().asString()
                .startsWith("@Task method Tasks.run parameter teams[].shift.starts[] is a java.time.LocalTime");
        assertThat(compilation.errorLines()).containsExactly(SHIFT_LINE);
    }

    @Test
    void isOnTheInnermostFieldThatIsCompiledWithTheTask() {
        Compilation compilation = TestCompiler.compile(output, List.of(library(SHIFT)), List.of(),
                task("Team team"), TEAM);

        assertThat(compilation.errors()).singleElement().asString()
                .startsWith("@Task method Tasks.run parameter team.shift.starts[] is a java.time.LocalTime");
        assertThat(compilation.errorLines()).containsExactly("Team.java: Shift shift) {");
    }

    @Test
    void isOnTheFieldOfARecordNestedInAnotherClass() {
        Source holder = Source.of("fixtures.Holder", """
                package fixtures;

                public final class Holder {

                    public record Slot(
                            java.time.LocalTime start) {
                    }
                }
                """);

        Compilation compilation = TestCompiler.compile(output, task("Holder.Slot slot"), holder);

        assertThat(compilation.errorLines()).containsExactly("Holder.java: java.time.LocalTime start) {");
    }

    @Test
    void isOnTheFieldOfARecordAnotherProcessorGenerates() {
        Compilation compilation = TestCompiler.compile(output, List.of(new SourceGenerator(SHIFT)),
                task("fixtures.shifts.Shift shift"));

        assertThat(compilation.errors()).hasSize(1);
        assertThat(compilation.errorLines()).containsExactly(SHIFT_LINE);
    }

    @Test
    void isOnTheFieldWhenTheTaskIsReadAgainInALaterRound() {
        Source generated = Source.of("fixtures.Extra", """
                package fixtures;

                public record Extra(String id) {
                }
                """);

        Compilation compilation = TestCompiler.compile(output, List.of(new SourceGenerator(generated)),
                task("Extra extra, fixtures.shifts.Shift shift"), SHIFT);

        assertThat(compilation.errors()).hasSize(1);
        assertThat(compilation.errorLines()).containsExactly(SHIFT_LINE);
    }

    @Test
    void isOnTheParameterWhenTheFirstTaskIsInAGeneratedClass() {
        Source generated = task("fixtures.shifts.Shift shift");

        Compilation compilation = TestCompiler.compile(output, List.of(new SourceGenerator(generated)), SHIFT);

        assertThat(compilation.errors()).hasSize(1);
        assertThat(compilation.errorLines()).containsExactly("Tasks.java: fixtures.shifts.Shift shift) {");
    }

    @Test
    void isOnTheFieldWhenTheSourcesHaveATaskNextToTheGeneratedClass() {
        Source generated = task("fixtures.shifts.Shift shift");
        Source written = Source.of("fixtures.Written", """
                package fixtures;

                import dev.brokoli.task.Rows;
                import dev.brokoli.task.Task;

                public final class Written {

                    @Task
                    public static Rows run(Rows input) {
                        return input;
                    }
                }
                """);

        Compilation compilation = TestCompiler.compile(output, List.of(new SourceGenerator(generated)),
                written, SHIFT);

        assertThat(compilation.errors()).hasSize(1);
        assertThat(compilation.errorLines()).containsExactly(SHIFT_LINE);
    }

    @Test
    void isReportedForEachTaskThatUsesTheRecord() {
        Source tasks = Source.of("fixtures.Tasks", """
                package fixtures;

                import dev.brokoli.task.Rows;
                import dev.brokoli.task.Task;
                import fixtures.shifts.Shift;

                public final class Tasks {

                    @Task
                    public static Rows open(Rows input, Shift shift) {
                        return input;
                    }

                    @Task
                    public static Rows close(Rows input, Shift shift) {
                        return input;
                    }
                }
                """);

        Compilation compilation = TestCompiler.compile(output, tasks, SHIFT);

        assertThat(compilation.errors()).hasSize(2)
                .anySatisfy(error -> assertThat(error).startsWith("@Task method Tasks.open parameter shift.starts[]"))
                .anySatisfy(error -> assertThat(error).startsWith("@Task method Tasks.close parameter shift.starts[]"));
        assertThat(compilation.errorLines()).containsExactly(SHIFT_LINE, SHIFT_LINE);
    }

    @Test
    void namesThePackageOfTheTaskWhenTheFieldsTypeCannotBeReached() {
        Source crate = Source.of("fixtures.crates.Crate", """
                package fixtures.crates;

                public record Crate(
                        String id,
                        Label label) {
                }

                record Label(String text) {
                }
                """);
        Source tasks = Source.of("fixtures.Tasks", """
                package fixtures;

                import dev.brokoli.task.Rows;
                import dev.brokoli.task.Task;
                import fixtures.crates.Crate;
                import java.util.List;

                public final class Tasks {

                    @Task
                    public static Rows run(List<Crate> input) {
                        return Rows.empty();
                    }
                }
                """);

        Compilation compilation = TestCompiler.compile(output, tasks, crate);

        assertThat(compilation.errors()).containsExactly(
                "@Task method Tasks.run input.label is fixtures.crates.Label, which the generated task class in "
                        + "package fixtures cannot reach: fixtures.crates.Label is not public and is in another "
                        + "package; make it public");
        assertThat(compilation.errorLines()).containsExactly("Crate.java: Label label) {");
    }

    @Test
    void isOnTheFieldWhoseNameIsNotABrokoliIdentifier() {
        Source price = Source.of("fixtures.Price", """
                package fixtures;

                public record Price(
                        long amount,
                        String $unit) {
                }
                """);

        Compilation compilation = TestCompiler.compile(output, task("Price price"), price);

        assertThat(compilation.errors()).singleElement().asString()
                .startsWith("@Task method Tasks.run parameter price.$unit has a name that is not");
        assertThat(compilation.errorLines()).containsExactly("Price.java: String $unit) {");
    }

    private Path library(Source source) {
        Path library = output.resolve("library");
        assertThat(TestCompiler.compile(library, source).errors()).isEmpty();
        return library;
    }

    private static Source task(String parameter) {
        return Source.of("fixtures.Tasks", """
                package fixtures;

                import dev.brokoli.task.Rows;
                import dev.brokoli.task.Task;
                import java.util.List;

                public final class Tasks {

                    @Task
                    public static Rows run(
                            Rows input,
                            %s) {
                        return input;
                    }
                }
                """.formatted(parameter));
    }
}
