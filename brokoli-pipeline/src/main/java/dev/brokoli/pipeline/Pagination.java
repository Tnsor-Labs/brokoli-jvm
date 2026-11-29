package dev.brokoli.pipeline;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * How a {@code source_api} node reads an endpoint page by page, adding the records of every page to one dataset.
 * Start from the factory of the strategy, which takes what the server needs for it, and change what differs:
 *
 * <pre>{@code
 * Pagination.offset(100).maxRecords(30_000).endFlag("endOfRecords")
 *         .execution(PageExecution.options().maxConcurrency(4).requestsPerSecond(5))
 * }</pre>
 *
 * <p>The server stops at an empty page, at the most records if set, and at the end the strategy reads: the end flag
 * of an {@code offset} pagination, the total pages of a {@code numbered} one, or a page with no cursor or next link.
 * Each strategy takes only its own fields, as the Python SDK's {@code offset_pages}, {@code cursor_pages},
 * {@code numbered_pages}, {@code next_link_pages} and {@code link_header_pages} do.
 *
 * @param strategy how the node asks for the next page
 * @param pageSize the records an {@link PaginationStrategy#OFFSET} pagination asks for in a page
 * @param maxRecords the most records an {@link PaginationStrategy#OFFSET} pagination reads, if set
 * @param offsetParam the query parameter that holds the offset of an {@link PaginationStrategy#OFFSET} pagination
 * @param limitParam the query parameter that holds the page size of an {@link PaginationStrategy#OFFSET} pagination
 * @param endFlag the dot path to a boolean in the body that is true on the last page of an
 *        {@link PaginationStrategy#OFFSET} pagination, if set
 * @param cursorPath the dot path to the next cursor in the body of a {@link PaginationStrategy#CURSOR} pagination
 * @param cursorParam the query parameter that sends the cursor of a {@link PaginationStrategy#CURSOR} pagination
 * @param pageParam the query parameter that holds the page number of a {@link PaginationStrategy#NUMBERED}
 *        pagination
 * @param start the first page number of a {@link PaginationStrategy#NUMBERED} pagination
 * @param totalPagesPath the dot path to the number of pages in the body of a {@link PaginationStrategy#NUMBERED}
 *        pagination, if set
 * @param nextPath the dot path to the next page's URL in the body of a {@link PaginationStrategy#NEXT_LINK}
 *        pagination
 * @param rel the {@code rel} of the next page's link in the {@code Link} header of a
 *        {@link PaginationStrategy#LINK_HEADER} pagination
 * @param execution how the node runs its requests, if set
 */
public record Pagination(PaginationStrategy strategy, OptionalInt pageSize, OptionalInt maxRecords,
        Optional<String> offsetParam, Optional<String> limitParam, Optional<String> endFlag,
        Optional<String> cursorPath, Optional<String> cursorParam, Optional<String> pageParam, OptionalInt start,
        Optional<String> totalPagesPath, Optional<String> nextPath, Optional<String> rel,
        Optional<PageExecution> execution) {

    private static final String DEFAULT_OFFSET_PARAM = "offset";
    private static final String DEFAULT_LIMIT_PARAM = "limit";
    private static final int FIRST_PAGE = 1;
    private static final String DEFAULT_REL = "next";

    /**
     * Creates the options.
     *
     * @param strategy how the node asks for the next page
     * @param pageSize the page size, if set
     * @param maxRecords the most records, if set
     * @param offsetParam the offset's query parameter, if set
     * @param limitParam the page size's query parameter, if set
     * @param endFlag the end flag's path, if set
     * @param cursorPath the cursor's path, if set
     * @param cursorParam the cursor's query parameter, if set
     * @param pageParam the page number's query parameter, if set
     * @param start the first page number, if set
     * @param totalPagesPath the number of pages' path, if set
     * @param nextPath the next page URL's path, if set
     * @param rel the next page link's {@code rel}, if set
     * @param execution how the node runs its requests, if set
     * @throws IllegalArgumentException if a field the strategy needs is missing or empty, a field of another
     *         strategy is set, a path is empty, or the page size or the most records is not positive
     * @throws NullPointerException if a value is {@code null}
     */
    public Pagination {
        Objects.requireNonNull(strategy, "strategy");
        Objects.requireNonNull(pageSize, "pageSize");
        Objects.requireNonNull(maxRecords, "maxRecords");
        Objects.requireNonNull(offsetParam, "offsetParam");
        Objects.requireNonNull(limitParam, "limitParam");
        Objects.requireNonNull(endFlag, "endFlag");
        Objects.requireNonNull(cursorPath, "cursorPath");
        Objects.requireNonNull(cursorParam, "cursorParam");
        Objects.requireNonNull(pageParam, "pageParam");
        Objects.requireNonNull(start, "start");
        Objects.requireNonNull(totalPagesPath, "totalPagesPath");
        Objects.requireNonNull(nextPath, "nextPath");
        Objects.requireNonNull(rel, "rel");
        Objects.requireNonNull(execution, "execution");
        requireNumber(strategy, PaginationStrategy.OFFSET, "page size", pageSize, true);
        requireNumber(strategy, PaginationStrategy.OFFSET, "max records", maxRecords, false);
        requireText(strategy, PaginationStrategy.OFFSET, "offset param", offsetParam, true);
        requireText(strategy, PaginationStrategy.OFFSET, "limit param", limitParam, true);
        requireText(strategy, PaginationStrategy.OFFSET, "end flag", endFlag, false);
        requireText(strategy, PaginationStrategy.CURSOR, "cursor path", cursorPath, true);
        requireText(strategy, PaginationStrategy.CURSOR, "cursor param", cursorParam, true);
        requireText(strategy, PaginationStrategy.NUMBERED, "page param", pageParam, true);
        requireNumber(strategy, PaginationStrategy.NUMBERED, "start", start, true);
        requireText(strategy, PaginationStrategy.NUMBERED, "total pages path", totalPagesPath, false);
        requireText(strategy, PaginationStrategy.NEXT_LINK, "next path", nextPath, true);
        requireText(strategy, PaginationStrategy.LINK_HEADER, "rel", rel, true);
        positive("page size", pageSize);
        positive("max records", maxRecords);
    }

    /**
     * An offset pagination, {@code ?offset=200&limit=100}, with the query parameters {@code offset} and
     * {@code limit}.
     *
     * @param pageSize the records asked for in a page, such as {@code 100}
     * @return the options
     * @throws IllegalArgumentException if the page size is not positive
     */
    public static Pagination offset(int pageSize) {
        return new Pagination(PaginationStrategy.OFFSET, OptionalInt.of(pageSize), OptionalInt.empty(),
                Optional.of(DEFAULT_OFFSET_PARAM), Optional.of(DEFAULT_LIMIT_PARAM), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), OptionalInt.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * A cursor pagination, which sends the cursor read from each page to ask for the next one.
     *
     * @param cursorPath the dot path to the next cursor in the body, such as {@code "meta.next_cursor"}
     * @param cursorParam the query parameter that sends it, such as {@code "cursor"}
     * @return the options
     * @throws IllegalArgumentException if the path or the parameter is empty
     * @throws NullPointerException if the path or the parameter is {@code null}
     */
    public static Pagination cursor(String cursorPath, String cursorParam) {
        return new Pagination(PaginationStrategy.CURSOR, OptionalInt.empty(), OptionalInt.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.of(Objects.requireNonNull(cursorPath, "cursorPath")),
                Optional.of(Objects.requireNonNull(cursorParam, "cursorParam")), Optional.empty(),
                OptionalInt.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * A numbered pagination, {@code ?page=1}, {@code ?page=2}, starting from page 1.
     *
     * @param pageParam the query parameter that holds the page number, such as {@code "page"}
     * @return the options
     * @throws IllegalArgumentException if the parameter is empty
     * @throws NullPointerException if the parameter is {@code null}
     */
    public static Pagination numbered(String pageParam) {
        return new Pagination(PaginationStrategy.NUMBERED, OptionalInt.empty(), OptionalInt.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of(Objects.requireNonNull(pageParam, "pageParam")), OptionalInt.of(FIRST_PAGE),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * A next link pagination, which requests the URL each page's body holds, until a page holds none.
     *
     * @param nextPath the dot path to the next page's URL in the body, such as {@code "paging.next"}
     * @return the options
     * @throws IllegalArgumentException if the path is empty
     * @throws NullPointerException if the path is {@code null}
     */
    public static Pagination nextLink(String nextPath) {
        return new Pagination(PaginationStrategy.NEXT_LINK, OptionalInt.empty(), OptionalInt.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), OptionalInt.empty(), Optional.empty(),
                Optional.of(Objects.requireNonNull(nextPath, "nextPath")), Optional.empty(), Optional.empty());
    }

    /**
     * A link header pagination, which requests the {@code rel="next"} link of each page's {@code Link} header, as
     * RFC 8288 writes it, until a page has none.
     *
     * @return the options
     */
    public static Pagination linkHeader() {
        return new Pagination(PaginationStrategy.LINK_HEADER, OptionalInt.empty(), OptionalInt.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), OptionalInt.empty(), Optional.empty(), Optional.empty(), Optional.of(DEFAULT_REL),
                Optional.empty());
    }

    /**
     * These options with the most records an {@code offset} pagination reads.
     *
     * @param maxRecords the most records, such as {@code 30000}
     * @return the new options
     * @throws IllegalArgumentException if the pagination is not an {@code offset} one, or the number is not positive
     */
    public Pagination maxRecords(int maxRecords) {
        return new Pagination(strategy, pageSize, OptionalInt.of(maxRecords), offsetParam, limitParam, endFlag,
                cursorPath, cursorParam, pageParam, start, totalPagesPath, nextPath, rel, execution);
    }

    /**
     * These options with another query parameter for the offset of an {@code offset} pagination.
     *
     * @param offsetParam the parameter, such as {@code "skip"}
     * @return the new options
     * @throws IllegalArgumentException if the pagination is not an {@code offset} one, or the parameter is empty
     * @throws NullPointerException if the parameter is {@code null}
     */
    public Pagination offsetParam(String offsetParam) {
        return new Pagination(strategy, pageSize, maxRecords,
                Optional.of(Objects.requireNonNull(offsetParam, "offsetParam")), limitParam, endFlag, cursorPath,
                cursorParam, pageParam, start, totalPagesPath, nextPath, rel, execution);
    }

    /**
     * These options with another query parameter for the page size of an {@code offset} pagination.
     *
     * @param limitParam the parameter, such as {@code "take"}
     * @return the new options
     * @throws IllegalArgumentException if the pagination is not an {@code offset} one, or the parameter is empty
     * @throws NullPointerException if the parameter is {@code null}
     */
    public Pagination limitParam(String limitParam) {
        return new Pagination(strategy, pageSize, maxRecords, offsetParam,
                Optional.of(Objects.requireNonNull(limitParam, "limitParam")), endFlag, cursorPath, cursorParam,
                pageParam, start, totalPagesPath, nextPath, rel, execution);
    }

    /**
     * These options with the dot path to a boolean that is true on the last page of an {@code offset} pagination.
     *
     * @param endFlag the path, such as {@code "endOfRecords"}
     * @return the new options
     * @throws IllegalArgumentException if the pagination is not an {@code offset} one, or the path is empty
     * @throws NullPointerException if the path is {@code null}
     */
    public Pagination endFlag(String endFlag) {
        return new Pagination(strategy, pageSize, maxRecords, offsetParam, limitParam,
                Optional.of(Objects.requireNonNull(endFlag, "endFlag")), cursorPath, cursorParam, pageParam, start,
                totalPagesPath, nextPath, rel, execution);
    }

    /**
     * These options with another first page number of a {@code numbered} pagination.
     *
     * @param start the number, such as {@code 0} for an endpoint whose pages start at zero
     * @return the new options
     * @throws IllegalArgumentException if the pagination is not a {@code numbered} one
     */
    public Pagination start(int start) {
        return new Pagination(strategy, pageSize, maxRecords, offsetParam, limitParam, endFlag, cursorPath,
                cursorParam, pageParam, OptionalInt.of(start), totalPagesPath, nextPath, rel, execution);
    }

    /**
     * These options with the dot path to the number of pages in the body of a {@code numbered} pagination.
     *
     * @param totalPagesPath the path, such as {@code "meta.total_pages"}
     * @return the new options
     * @throws IllegalArgumentException if the pagination is not a {@code numbered} one, or the path is empty
     * @throws NullPointerException if the path is {@code null}
     */
    public Pagination totalPagesPath(String totalPagesPath) {
        return new Pagination(strategy, pageSize, maxRecords, offsetParam, limitParam, endFlag, cursorPath,
                cursorParam, pageParam, start, Optional.of(Objects.requireNonNull(totalPagesPath, "totalPagesPath")),
                nextPath, rel, execution);
    }

    /**
     * These options with another {@code rel} for the next page's link of a {@code link_header} pagination.
     *
     * @param rel the {@code rel}, such as {@code "next-page"}
     * @return the new options
     * @throws IllegalArgumentException if the pagination is not a {@code link_header} one, or the {@code rel} is
     *         empty
     * @throws NullPointerException if the {@code rel} is {@code null}
     */
    public Pagination rel(String rel) {
        return new Pagination(strategy, pageSize, maxRecords, offsetParam, limitParam, endFlag, cursorPath,
                cursorParam, pageParam, start, totalPagesPath, nextPath, Optional.of(Objects.requireNonNull(rel,
                "rel")), execution);
    }

    /**
     * These options with how the node runs its requests. Options that set nothing write no {@code execution}.
     *
     * @param execution how the node runs its requests, such as {@code PageExecution.options().pageMaxRetries(3)}
     * @return the new options
     * @throws NullPointerException if the options are {@code null}
     */
    public Pagination execution(PageExecution execution) {
        return new Pagination(strategy, pageSize, maxRecords, offsetParam, limitParam, endFlag, cursorPath,
                cursorParam, pageParam, start, totalPagesPath, nextPath, rel,
                Optional.of(Objects.requireNonNull(execution, "execution")));
    }

    private static void requireText(PaginationStrategy strategy, PaginationStrategy owner, String what,
            Optional<String> value, boolean needed) {
        requireFor(strategy, owner, what, value.orElse(null), needed);
        if (strategy == owner && value.filter(String::isEmpty).isPresent()) {
            throw new IllegalArgumentException(needed ? named(owner) + " pagination needs " + article(what) + what
                    : "the " + what + " of " + named(owner) + " pagination is empty");
        }
    }

    private static void requireNumber(PaginationStrategy strategy, PaginationStrategy owner, String what,
            OptionalInt value, boolean needed) {
        requireFor(strategy, owner, what, value.isPresent() ? String.valueOf(value.getAsInt()) : null, needed);
    }

    private static void requireFor(PaginationStrategy strategy, PaginationStrategy owner, String what, String value,
            boolean needed) {
        if (strategy == owner && needed && value == null) {
            throw new IllegalArgumentException(named(owner) + " pagination needs " + article(what) + what);
        }
        if (strategy != owner && value != null) {
            throw new IllegalArgumentException("the " + what + " " + value + " is only read by " + named(owner)
                    + " pagination, but the strategy is " + strategy.irValue());
        }
    }

    private static void positive(String what, OptionalInt value) {
        value.ifPresent(number -> {
            if (number < 1) {
                throw new IllegalArgumentException("the " + what + " " + number + " is not positive");
            }
        });
    }

    private static String named(PaginationStrategy strategy) {
        return article(strategy.irValue()) + strategy.irValue();
    }

    private static String article(String word) {
        return "aeiou".indexOf(word.charAt(0)) >= 0 ? "an " : "a ";
    }
}
