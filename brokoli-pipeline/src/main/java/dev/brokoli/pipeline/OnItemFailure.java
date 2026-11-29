package dev.brokoli.pipeline;

/**
 * What a failed item does to a node that runs once per item of a collection, as {@link NodeMap} says.
 */
public enum OnItemFailure {

    /**
     * Stops the node at the first failed item, which is what the server does unless told otherwise.
     */
    FAIL("fail"),

    /**
     * Runs every item, then fails the node if any item failed.
     */
    CONTINUE("continue"),

    /**
     * Leaves the failed items out of the node's output, and fails the node only when no item succeeded.
     */
    SKIP("skip");

    private final String irValue;

    OnItemFailure(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
