package dev.brokoli.pipeline;

/**
 * What the boundaries of a {@code migrate} node's partition are.
 */
public enum PartitionStrategy {

    /**
     * The boundaries are numbers.
     */
    NUMERIC("numeric"),

    /**
     * The boundaries are RFC 3339 timestamps, compared as instants.
     */
    DATE("date");

    private final String irValue;

    PartitionStrategy(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
