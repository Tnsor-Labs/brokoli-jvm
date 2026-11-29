package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class InterpolationTest {

    @Test
    void writesEachReferenceInTheNamespaceTheServerResolves() {
        assertThat(Interpolation.secret("items_key")).isEqualTo("${secret.items_key}");
        assertThat(Interpolation.param("since")).isEqualTo("${param.since}");
        assertThat(Interpolation.variable("region")).isEqualTo("${var.region}");
        assertThat(Interpolation.env("REGION")).isEqualTo("${env.REGION}");
    }

    @Test
    void goesInsideALargerValueAndInAMapOfStrings() {
        Pipeline p = Pipeline.builder("Orders").build();

        p.sourceApi("Fetch", SourceApi.options()
                .url("https://api.example.com/orders/" + Interpolation.param("day"))
                .headers(Map.of("Authorization", "Bearer " + Interpolation.secret("orders_token"))));

        assertThat(p.toJson()).contains("\"url\":\"https://api.example.com/orders/${param.day}\"",
                "\"headers\":{\"Authorization\":\"Bearer ${secret.orders_token}\"}");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void takesANameOfLettersDigitsDotsDashesAndUnderscoresAsBothSdks() {
        assertThat(Interpolation.secret("Items.key-2_b")).isEqualTo("${secret.Items.key-2_b}");
        for (String name : List.of("items key", "items}", "items$", "caf\u00e9", "a/b")) {
            assertThatThrownBy(() -> Interpolation.secret(name))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the secret name " + name + " may contain only letters, digits, dots, dashes and"
                            + " underscores");
        }
        assertThatThrownBy(() -> Interpolation.param("a b"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("the param name a b may contain");
    }

    @Test
    void refusesAnEmptyOrNullName() {
        assertThatThrownBy(() -> Interpolation.secret(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a reference to a secret needs a name");
        assertThatThrownBy(() -> Interpolation.variable(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a reference to a variable needs a name");
        assertThatThrownBy(() -> Interpolation.env(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a reference to an environment variable needs a name");
        assertThatThrownBy(() -> Interpolation.param(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("name");
    }
}
