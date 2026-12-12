package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConditionTest {

    @Test
    void startsWithNoExpressionAndNoNodeKey() {
        assertThat(Condition.options()).isEqualTo(new Condition("", Optional.empty()));
    }

    @Test
    void keepsTheExpressionAndTheNodeKey() {
        Condition options = Condition.options().nodeKey("gate").expression("row_count > 0");

        assertThat(options.expression()).isEqualTo("row_count > 0");
        assertThat(options.nodeKey()).contains("gate");
    }

    @Test
    void refusesANodeKeyTheServerRefuses() {
        assertThatThrownBy(() -> Condition.options().nodeKey("Gate"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("node key Gate does not match [a-z][a-z0-9_-]{0,63}");
        assertThatThrownBy(() -> new Condition("row_count > 0", Optional.of("1gate")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("node key 1gate does not match [a-z][a-z0-9_-]{0,63}");
    }

    @Test
    void refusesANullExpression() {
        assertThatThrownBy(() -> Condition.options().expression(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("expression");
    }
}
