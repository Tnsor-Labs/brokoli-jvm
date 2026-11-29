package dev.brokoli.pipeline;

/**
 * What a paginated {@code source_api} node retries when a request fails.
 */
public enum RetryScope {

    /**
     * The page whose request failed, which is what the server does unless told otherwise.
     */
    PAGE("page");

    private final String irValue;

    RetryScope(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
