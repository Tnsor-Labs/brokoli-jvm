package dev.brokoli.pipeline;

/**
 * How a {@code source_api} node asks for the next page.
 */
public enum PaginationStrategy {

    /**
     * An offset and a page size in the query, {@code ?offset=200&limit=100}.
     */
    OFFSET("offset"),

    /**
     * A cursor read from the body of the page before.
     */
    CURSOR("cursor"),

    /**
     * A page number in the query, {@code ?page=3}.
     */
    NUMBERED("numbered"),

    /**
     * The URL of the next page, read from the body of the page before.
     */
    NEXT_LINK("next_link"),

    /**
     * The URL of the next page, read from the {@code Link} header of the page before.
     */
    LINK_HEADER("link_header");

    private final String irValue;

    PaginationStrategy(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
