package dev.brokoli.task;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ArtifactTest {

    @Test
    void holdsWhereAFileIsAndRefusesANullOrANegativeSize() {
        assertThat(new Artifact("blob://a", "text/csv", 0, "sha256:0").sizeBytes()).isZero();

        assertThatThrownBy(() -> new Artifact(null, "text/csv", 1, "sha256:0"))
                .isInstanceOf(NullPointerException.class).hasMessage("uri");
        assertThatThrownBy(() -> new Artifact("blob://a", null, 1, "sha256:0"))
                .isInstanceOf(NullPointerException.class).hasMessage("mediaType");
        assertThatThrownBy(() -> new Artifact("blob://a", "text/csv", 1, null))
                .isInstanceOf(NullPointerException.class).hasMessage("checksum");
        assertThatThrownBy(() -> new Artifact("blob://a", "text/csv", -1, "sha256:0"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("sizeBytes must not be negative, got -1");
    }
}
