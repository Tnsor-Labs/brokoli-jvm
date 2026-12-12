package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WaitTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesEachConditionWithItsFieldInThePythonSdksOrder() {
        assertThat(config(Wait.fileExists("/data/*.csv").pollInterval("5m").timeout("4h")).toString())
                .isEqualTo("""
                        {"condition":"file_exists","path":"/data/*.csv","poll_interval":"5m","timeout":"4h"}""");
        assertThat(config(Wait.http("https://api.example.com/ready").expectStatus(204)).toString()).isEqualTo("""
                {"condition":"http","url":"https://api.example.com/ready","expect_status":204}""");
        assertThat(config(Wait.intervalElapsed().offset("-1h30m")).toString()).isEqualTo("""
                {"condition":"interval_elapsed","offset":"-1h30m"}""");
        assertThat(config(Wait.pipeline("nightly").timeout(Duration.ofMinutes(90))).toString()).isEqualTo("""
                {"condition":"pipeline","pipeline_id":"nightly","timeout":"5400s"}""");
    }

    @Test
    void passesItsInputThroughAsADatasetWithAnEdgeFromIt() {
        Pipeline p = Pipeline.builder("Daily").build();
        DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/in.csv"));

        DatasetRef waited = p.wait("Upstream done", rows, Wait.pipeline("nightly").nodeKey("upstream"));

        JsonNode ir = JSON.readTree(p.toJson());
        assertThat(waited.nodeId()).isEqualTo("upstream");
        assertThat(ir.path("nodes").get(1).path("capabilities").toString()).isEqualTo("""
                ["compute","dataset-output"]""");
        assertThat(ir.path("edges").toString()).isEqualTo("""
                [{"from":"read_1","to":"upstream"}]""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void writesADurationAsThePythonSdkWritesANumberOfSeconds() {
        Wait wait = Wait.intervalElapsed()
                .pollInterval(Duration.ofSeconds(300))
                .timeout(Duration.ofHours(4))
                .offset(Duration.ofMillis(500));

        assertThat(wait.pollInterval()).contains("300s");
        assertThat(wait.timeout()).contains("14400s");
        assertThat(wait.offset()).contains("500ms");
        assertThat(Wait.intervalElapsed().offset(Duration.ofMillis(-1500)).offset()).contains("-1500ms");
        assertThat(Wait.intervalElapsed().offset(Duration.ofSeconds(-5)).offset()).contains("-5s");
        assertThat(Wait.intervalElapsed().offset(Duration.ZERO).offset()).contains("0s");
    }

    @Test
    void refusesADurationFinerThanAMillisecond() {
        assertThatThrownBy(() -> Wait.intervalElapsed().offset(Duration.ofNanos(1_500_000)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the offset PT0.0015S is not a whole number of milliseconds, which a wait's durations are"
                        + " written in");
    }

    @Test
    void acceptsEveryFormOfAGoDurationAndRefusesOthers() {
        for (String duration : List.of("0", "-0", "+5s", "1.5h", ".5s", "5.s", "2h45m30.5s", "300ms", "10us",
                "10\u00b5s", "10\u03bcs", "7ns")) {
            assertThat(Wait.intervalElapsed().offset(duration).offset()).contains(duration);
        }
        for (String duration : List.of("", "5", "s", "1d", "5 s", "1h-5m", ".s", "--5s", "5sec")) {
            assertThatThrownBy(() -> Wait.intervalElapsed().offset(duration))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the offset " + duration + " is not a Go duration such as 30s or 2h30m");
        }
    }

    @Test
    void refusesAPollIntervalOrTimeoutThatIsNotPositiveAndAcceptsAZeroOrNegativeOffset() {
        for (String duration : List.of("0", "0s", "-5s", "0.0h")) {
            assertThatThrownBy(() -> Wait.intervalElapsed().pollInterval(duration))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the poll interval " + duration + " is not a positive duration");
            assertThatThrownBy(() -> Wait.intervalElapsed().timeout(duration))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the timeout " + duration + " is not a positive duration");
            assertThat(Wait.intervalElapsed().offset(duration).offset()).contains(duration);
        }
        assertThatThrownBy(() -> Wait.intervalElapsed().timeout(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the timeout 0s is not a positive duration");
        assertThatThrownBy(() -> Wait.intervalElapsed().pollInterval("4x"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the poll interval 4x is not a Go duration such as 30s or 2h30m");
        assertThat(Wait.intervalElapsed().pollInterval("+0.5s").pollInterval()).contains("+0.5s");
    }

    @Test
    void refusesAConditionWithoutItsFieldAndAFieldOfAnotherCondition() {
        assertThatThrownBy(() -> Wait.fileExists(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a file_exists wait needs a path");
        assertThatThrownBy(() -> Wait.http(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("an http wait needs a url");
        assertThatThrownBy(() -> Wait.pipeline(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a pipeline wait needs a pipeline id");
        assertThatThrownBy(() -> new Wait(WaitCondition.PIPELINE, Optional.of("/data/*.csv"), Optional.empty(),
                OptionalInt.empty(), Optional.empty(), Optional.of("nightly"), Optional.empty(), Optional.empty(),
                Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the path /data/*.csv is only read by a file_exists wait, but the condition is pipeline");
        assertThatThrownBy(() -> new Wait(WaitCondition.FILE_EXISTS, Optional.of("/data/*.csv"),
                Optional.of("https://x"), OptionalInt.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the url https://x is only read by an http wait, but the condition is file_exists");
        assertThatThrownBy(() -> new Wait(WaitCondition.HTTP, Optional.empty(), Optional.of("https://x"),
                OptionalInt.empty(), Optional.empty(), Optional.of("nightly"), Optional.empty(), Optional.empty(),
                Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the pipeline id nightly is only read by a pipeline wait, but the condition is http");
    }

    @Test
    void takesAnExpectedStatusOnlyOnAnHttpWaitAndBetween100And599() {
        assertThat(Wait.http("https://x").expectStatus(100).expectStatus()).hasValue(100);
        assertThat(Wait.http("https://x").expectStatus(599).expectStatus()).hasValue(599);
        assertThatThrownBy(() -> Wait.pipeline("nightly").expectStatus(200))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the expected status 200 is only read by an http wait, but the condition is pipeline");
        assertThatThrownBy(() -> Wait.http("https://x").expectStatus(99))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the expected status 99 is not between 100 and 599");
        assertThatThrownBy(() -> Wait.http("https://x").expectStatus(600))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the expected status 600 is not between 100 and 599");
    }

    @Test
    void writesAnOffsetOnAnyConditionAsBothSdksDo() {
        assertThat(config(Wait.fileExists("/data/*.csv").offset(Duration.ofMillis(500))).toString()).isEqualTo("""
                {"condition":"file_exists","path":"/data/*.csv","offset":"500ms"}""");
    }

    @Test
    void refusesANodeKeyTheServerRefuses() {
        assertThatThrownBy(() -> Wait.intervalElapsed().nodeKey("Ready"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("node key Ready does not match [a-z][a-z0-9_-]{0,63}");
    }

    private static JsonNode config(Wait wait) {
        Pipeline p = Pipeline.builder("Daily").build();
        p.wait("Ready", wait);
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
        return JSON.readTree(p.toJson()).path("nodes").get(0).path("config");
    }
}
