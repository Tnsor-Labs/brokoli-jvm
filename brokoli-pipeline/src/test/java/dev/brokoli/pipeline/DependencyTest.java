package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class DependencyTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Pipeline STOCK = Pipeline.builder("Shop Stock").build();

    @Test
    void writesAGateAndATriggerInTheKeyOrderOfThePythonSdk() {
        Pipeline p = Pipeline.builder("Report")
                .dependsOn(Dependency.gate("rates").state(DependencyState.COMPLETED).within(Duration.ofHours(1)),
                        Dependency.trigger("orders").state(DependencyState.FAILED).whenPaused(true))
                .build();

        assertThat(ir(p).path("dependency_rules").toString()).isEqualTo("""
                [{"pipeline_id":"rates","state":"completed","mode":"gate","within_seconds":3600},\
                {"pipeline_id":"orders","state":"failed","mode":"trigger","when_paused":true}]""");
        assertThat(ir(p).path("depends_on")).isEmpty();
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void waitsForASuccessAtAnyTimeAndLeavesAPausedPipelineAloneUnlessSet() {
        assertThat(Dependency.gate(STOCK)).isEqualTo(new Dependency(DependencyMode.GATE, "shop-stock",
                DependencyState.SUCCEEDED, Optional.empty(), false));
        assertThat(Dependency.trigger(STOCK)).isEqualTo(new Dependency(DependencyMode.TRIGGER, "shop-stock",
                DependencyState.SUCCEEDED, Optional.empty(), false));
        assertThat(Dependency.trigger("stock").whenPaused(true).whenPaused(false))
                .isEqualTo(Dependency.trigger("stock"));
        assertThat(Dependency.gate("stock").whenPaused(false)).isEqualTo(Dependency.gate("stock"));
    }

    @ParameterizedTest
    @EnumSource(DependencyMode.class)
    void refusesAnEmptyPipelineId(DependencyMode mode) {
        assertThatThrownBy(() -> new Dependency(mode, "", DependencyState.SUCCEEDED, Optional.empty(), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a dependency needs the id of the other pipeline");
    }

    @Test
    void refusesAnOptionOfTheOtherMode() {
        assertThatThrownBy(() -> Dependency.gate("rates").whenPaused(true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("whenPaused is only for a trigger, but the dependency on rates is a gate, which never"
                        + " starts the pipeline");
        assertThatThrownBy(() -> Dependency.trigger("orders").within(Duration.ofHours(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the time limit PT1H of the dependency on orders is only read for a gate, but the"
                        + " dependency is a trigger, which starts the pipeline as soon as a run of the other one ends");
    }

    @Test
    void takesATimeLimitFromOneSecondToTheServersLimit() {
        Dependency gate = Dependency.gate("rates");

        assertThat(gate.within(Duration.ofSeconds(1)).within()).contains(Duration.ofSeconds(1));
        assertThat(gate.within(Duration.ofDays(36_500)).within()).contains(Duration.ofDays(36_500));
        assertThatThrownBy(() -> gate.within(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the time limit PT0S of the dependency on rates is not positive");
        assertThatThrownBy(() -> gate.within(Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the time limit PT-1S of the dependency on rates is not positive");
        assertThatThrownBy(() -> gate.within(Duration.ofMillis(1500)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the time limit PT1.5S of the dependency on rates is not a whole number of seconds, which"
                        + " the server takes");
        assertThatThrownBy(() -> gate.within(Duration.ofDays(36_500).plusSeconds(1)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the time limit PT876000H1S of the dependency on rates is more than 36500 days, the"
                        + " server's limit");
    }

    private static JsonNode ir(Pipeline p) {
        return JSON.readTree(p.toJson());
    }
}
