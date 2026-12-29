package dev.brokoli.task;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EffectsTest {

    private static final String KEY_VARIABLE = "BROKOLI_EFFECT_IDEMPOTENCY_KEY";
    private static final String NO_KEY = "there is no idempotency key: BROKOLI_EFFECT_IDEMPOTENCY_KEY is not set; a task"
            + " gets one when it is declared with @Task(effects = Effects.IDEMPOTENT_WITH_KEY) and runs on a Brokoli"
            + " server v0.35.1 or newer";

    @Test
    void readsTheKeyTheServerSets() {
        assertThat(Effects.idempotencyKey(Map.of(KEY_VARIABLE, "ab12"))).isEqualTo("ab12");
    }

    @Test
    void refusesToGoOnWithoutAKey() {
        assertThatThrownBy(() -> Effects.idempotencyKey(Map.of("PATH", "/bin")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(NO_KEY);
        assertThatThrownBy(() -> Effects.idempotencyKey(Map.of(KEY_VARIABLE, " ")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(NO_KEY);
    }

    @Test
    void hasNoKeyOutsideOfARun() {
        assertThatThrownBy(Effects::idempotencyKey)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage(NO_KEY);
    }
}
