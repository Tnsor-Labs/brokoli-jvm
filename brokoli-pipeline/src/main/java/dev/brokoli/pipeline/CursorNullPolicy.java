package dev.brokoli.pipeline;

/**
 * What a run of a {@code migrate} does when rows have no value in its cursor column, as
 * {@link Migrate#cursorNullPolicy(CursorNullPolicy)} says.
 */
public enum CursorNullPolicy {

    /**
     * The run fails before it copies any row.
     */
    STOP("stop"),

    /**
     * The run logs how many there are and goes on.
     */
    WARN("warn");

    private final String irValue;

    CursorNullPolicy(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
