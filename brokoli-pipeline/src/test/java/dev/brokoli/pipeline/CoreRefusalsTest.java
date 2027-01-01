package dev.brokoli.pipeline;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class CoreRefusalsTest {

    private static final Path CASES = Path.of(System.getProperty("brokoli.core-contract", "../core-contract"))
            .resolve("refusals/cases.json");
    private static final Path WRITTEN = Path.of("target/core-refusals/cases.json");

    @TempDir
    static Path folder;

    private static List<RefusalCase> cases;

    @BeforeAll
    static void readTheCases() throws IOException {
        cases = CoreRefusals.all(MappedTaskTest.project(folder), PortRulesTest.project(folder));
    }

    static Stream<Arguments> cases() {
        return cases.stream().map(refusal -> Arguments.of(refusal.name(), refusal));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("cases")
    void acceptsThePipelineAndRefusesTheOneThatDiffersByTheRule(String name, RefusalCase refusal) {
        assertThat(refusal.accepted().get().validate()).isEmpty();
        assertThat(refusal.refusedIr()).isNotEqualTo(refusal.acceptedIr());
        assertThat(refusal.problems()).isNotEmpty();
    }

    @Test
    void namesEachCaseOnce() {
        assertThat(cases).extracting(RefusalCase::name).doesNotHaveDuplicates();
    }

    @Test
    void theCasesCoreChecksAreTheOnesThisBuilderWrites() throws IOException {
        String written = cases.stream()
                .map(RefusalCase::json)
                .collect(Collectors.joining(",\n", "[\n", "\n]\n"));
        Files.createDirectories(WRITTEN.getParent());
        Files.writeString(WRITTEN, written);

        assertThat(CASES).as("copy %s to %s when a case changed", WRITTEN.toAbsolutePath(), CASES).exists()
                .content().isEqualTo(written);
    }
}
