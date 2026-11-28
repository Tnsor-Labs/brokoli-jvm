package dev.brokoli.pipeline;

/**
 * What a {@code wait} node waits for.
 */
public enum WaitCondition {

    /**
     * A path or glob in a data directory the server allows matches something.
     */
    FILE_EXISTS("file_exists"),

    /**
     * A {@code GET} of a URL returns the expected status, 200 unless set.
     */
    HTTP("http"),

    /**
     * The run's data interval has ended, plus the offset if set.
     */
    INTERVAL_ELAPSED("interval_elapsed"),

    /**
     * The latest run of another pipeline succeeded.
     */
    PIPELINE("pipeline");

    private final String irValue;

    WaitCondition(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
