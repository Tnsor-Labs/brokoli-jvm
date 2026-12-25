package dev.brokoli.pipeline;

/**
 * How a run of another pipeline has to end for a {@link Dependency} on it.
 */
public enum DependencyState {

    /**
     * It succeeded. The default, as in the Python SDK.
     */
    SUCCEEDED("succeeded"),

    /**
     * It ended, whether it succeeded, failed or was cancelled.
     */
    COMPLETED("completed"),

    /**
     * It failed.
     */
    FAILED("failed");

    private final String irValue;

    DependencyState(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
