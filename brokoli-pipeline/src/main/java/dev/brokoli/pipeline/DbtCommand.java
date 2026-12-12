package dev.brokoli.pipeline;

/**
 * The dbt command a {@code dbt} node runs, one of those the server runs.
 */
public enum DbtCommand {

    /**
     * Builds the selected models. The default, as in the Python SDK.
     */
    RUN("run"),

    /**
     * Runs the selected tests.
     */
    TEST("test"),

    /**
     * Builds and tests the selected models, seeds and snapshots in order.
     */
    BUILD("build"),

    /**
     * Loads the project's seed files.
     */
    SEED("seed"),

    /**
     * Runs the project's snapshots.
     */
    SNAPSHOT("snapshot"),

    /**
     * Compiles the selected models' SQL without running it.
     */
    COMPILE("compile"),

    /**
     * Lists the selected resources.
     */
    LS("ls");

    private final String irValue;

    DbtCommand(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
