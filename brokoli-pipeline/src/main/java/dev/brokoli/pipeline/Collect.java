package dev.brokoli.pipeline;

/**
 * How the outputs of a group's runs, one per item, become the group's one output, as {@link Group} says.
 */
public enum Collect {

    /**
     * Appends the rows of every item's output into one dataset, the default.
     */
    UNION("union"),

    /**
     * Discards every item's output, for a group run for what its sinks write, so the group's output is empty.
     */
    NONE("none"),

    /**
     * Makes one row per item, with the item's key and its output under {@code rows}, so another group can run once
     * per item of the result.
     */
    LIST("list");

    private final String irValue;

    Collect(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
