package dev.brokoli.pipeline;

/**
 * What a run of a {@code migrate} does with a column the source has and the target table does not, as
 * {@link Migrate#driftPolicy(DriftPolicy)} says.
 */
public enum DriftPolicy {

    /**
     * The column is added to the target table. What the server does unless told otherwise.
     */
    ADD("add"),

    /**
     * The run fails without changing the target table.
     */
    FAIL("fail"),

    /**
     * The column is left out of the copy.
     */
    IGNORE("ignore");

    private final String irValue;

    DriftPolicy(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
