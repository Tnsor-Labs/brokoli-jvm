package dev.brokoli.pipeline;

/**
 * Which row an upsert writes when several rows of its input have the same key columns, as
 * {@link SinkDb#dedupPolicy(DedupPolicy)} and {@link Migrate#dedupPolicy(DedupPolicy)} say.
 */
public enum DedupPolicy {

    /**
     * The last one. What the server does unless told otherwise.
     */
    LATEST("latest"),

    /**
     * The first one.
     */
    FIRST("first"),

    /**
     * None of them: the run fails before anything is written.
     */
    FAIL("fail");

    private final String irValue;

    DedupPolicy(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
