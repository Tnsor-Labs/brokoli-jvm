package dev.brokoli.pipeline;

import java.time.Duration;

/**
 * The execution profiles a {@code source_api} node can have. Each one is made with its factory in
 * {@link ExecutionProfile}.
 */
public enum ProfileKind {

    /**
     * Few requests at once and in a second, with checkpoints, for an API that is open to everyone.
     */
    PUBLIC_API_SAFE("public_api_safe", false, 3, Duration.ofSeconds(1)),

    /**
     * More requests at once, at a rate the caller gives.
     */
    HIGH_THROUGHPUT("high_throughput", false, 2, Duration.ofMillis(500)),

    /**
     * One request at a time, and a run that fails when a setting of the profile would have no effect.
     */
    STRICT("strict", true, 2, Duration.ofSeconds(1));

    static final int VERSION = 1;
    static final Backoff RETRY_BACKOFF = Backoff.EXPONENTIAL;
    static final Duration TIMEOUT = Duration.ofSeconds(30);

    private final String irValue;
    private final boolean strict;
    private final int retries;
    private final Duration retryDelay;

    ProfileKind(String irValue, boolean strict, int retries, Duration retryDelay) {
        this.irValue = irValue;
        this.strict = strict;
        this.retries = retries;
        this.retryDelay = retryDelay;
    }

    String irValue() {
        return irValue;
    }

    boolean isStrict() {
        return strict;
    }

    int retries() {
        return retries;
    }

    Duration retryDelay() {
        return retryDelay;
    }
}
