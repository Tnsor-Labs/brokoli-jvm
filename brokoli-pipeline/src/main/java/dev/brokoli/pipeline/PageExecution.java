package dev.brokoli.pipeline;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;

/**
 * How a paginated {@code source_api} node runs its requests: how many at once, how fast, how often it saves where it
 * is, and how it retries a page. Start from {@link #options()} and set what differs:
 *
 * <pre>{@code
 * PageExecution.options().maxConcurrency(4).requestsPerSecond(5).pageMaxRetries(3)
 * }</pre>
 *
 * <p>The server reads it only while it pages, so it is set on a {@link Pagination}. An {@link ExecutionProfile} sets
 * all of it at once. What neither sets keeps the server's behaviour: one request at a time, no rate limit, no
 * checkpoint, and a page retried as many times as the node, or twice when the node sets no retries, with the node's
 * backoff. Only an {@code offset} or a {@code numbered} pagination runs several requests at once; the others need
 * the page before to ask for the next one.
 *
 * @param maxConcurrency the number of requests the node runs at once, if set
 * @param requestsPerSecond the most requests the node sends in a second, if set
 * @param retryScope what the node retries when a request fails, if set
 * @param checkpointEvery the number of pages after which the node saves where it is, so a retry or a resumed run
 *        starts from there, if set
 * @param pageMaxRetries the number of times a page's request is retried, if set; {@code 0} retries no page while
 *        the node's own retries still apply
 * @param pageRetryBackoff how the wait between two tries of a page grows, if set
 */
public record PageExecution(OptionalInt maxConcurrency, OptionalDouble requestsPerSecond,
        Optional<RetryScope> retryScope, OptionalInt checkpointEvery, OptionalInt pageMaxRetries,
        Optional<Backoff> pageRetryBackoff) {

    /**
     * Creates the options.
     *
     * @param maxConcurrency the number of requests at once, if set
     * @param requestsPerSecond the most requests in a second, if set
     * @param retryScope what is retried, if set
     * @param checkpointEvery the pages between two checkpoints, if set
     * @param pageMaxRetries the retries of a page, if set
     * @param pageRetryBackoff the backoff between two tries of a page, if set
     * @throws IllegalArgumentException if the number of requests at once or the pages between two checkpoints is
     *         not positive, the requests in a second is not a positive finite number, or the retries of a page is
     *         negative
     * @throws NullPointerException if a value is {@code null}
     */
    public PageExecution {
        Objects.requireNonNull(maxConcurrency, "maxConcurrency");
        Objects.requireNonNull(requestsPerSecond, "requestsPerSecond");
        Objects.requireNonNull(retryScope, "retryScope");
        Objects.requireNonNull(checkpointEvery, "checkpointEvery");
        Objects.requireNonNull(pageMaxRetries, "pageMaxRetries");
        Objects.requireNonNull(pageRetryBackoff, "pageRetryBackoff");
        requirePositive("max concurrency", maxConcurrency);
        requestsPerSecond.ifPresent(rate -> {
            if (!(rate > 0) || Double.isInfinite(rate)) {
                throw new IllegalArgumentException("the requests per second " + rate + " is not a positive finite"
                        + " number");
            }
        });
        requirePositive("checkpoint every", checkpointEvery);
        pageMaxRetries.ifPresent(retries -> {
            if (retries < 0) {
                throw new IllegalArgumentException("the page max retries " + retries + " is negative");
            }
        });
    }

    /**
     * The default options, which set nothing.
     *
     * @return the default options
     */
    public static PageExecution options() {
        return new PageExecution(OptionalInt.empty(), OptionalDouble.empty(), Optional.empty(), OptionalInt.empty(),
                OptionalInt.empty(), Optional.empty());
    }

    /**
     * These options with another number of requests the node runs at once.
     *
     * @param maxConcurrency the number, such as {@code 4}
     * @return the new options
     * @throws IllegalArgumentException if the number is not positive
     */
    public PageExecution maxConcurrency(int maxConcurrency) {
        return new PageExecution(OptionalInt.of(maxConcurrency), requestsPerSecond, retryScope, checkpointEvery,
                pageMaxRetries, pageRetryBackoff);
    }

    /**
     * These options with another limit on the requests the node sends in a second.
     *
     * @param requestsPerSecond the limit, such as {@code 5} or {@code 0.5} for one request every two seconds
     * @return the new options
     * @throws IllegalArgumentException if the limit is not a positive finite number
     */
    public PageExecution requestsPerSecond(double requestsPerSecond) {
        return new PageExecution(maxConcurrency, OptionalDouble.of(requestsPerSecond), retryScope, checkpointEvery,
                pageMaxRetries, pageRetryBackoff);
    }

    /**
     * These options with what the node retries when a request fails.
     *
     * @param retryScope what is retried, such as {@link RetryScope#PAGE}
     * @return the new options
     * @throws NullPointerException if the scope is {@code null}
     */
    public PageExecution retryScope(RetryScope retryScope) {
        return new PageExecution(maxConcurrency, requestsPerSecond,
                Optional.of(Objects.requireNonNull(retryScope, "retryScope")), checkpointEvery, pageMaxRetries,
                pageRetryBackoff);
    }

    /**
     * These options with another number of pages after which the node saves where it is.
     *
     * @param checkpointEvery the number of pages, such as {@code 10}
     * @return the new options
     * @throws IllegalArgumentException if the number is not positive
     */
    public PageExecution checkpointEvery(int checkpointEvery) {
        return new PageExecution(maxConcurrency, requestsPerSecond, retryScope, OptionalInt.of(checkpointEvery),
                pageMaxRetries, pageRetryBackoff);
    }

    /**
     * These options with another number of times a page's request is retried.
     *
     * @param pageMaxRetries the number, such as {@code 3}, or {@code 0} to retry no page
     * @return the new options
     * @throws IllegalArgumentException if the number is negative
     */
    public PageExecution pageMaxRetries(int pageMaxRetries) {
        return new PageExecution(maxConcurrency, requestsPerSecond, retryScope, checkpointEvery,
                OptionalInt.of(pageMaxRetries), pageRetryBackoff);
    }

    /**
     * These options with another way the wait between two tries of a page grows.
     *
     * @param pageRetryBackoff the backoff, such as {@link Backoff#LINEAR}
     * @return the new options
     * @throws NullPointerException if the backoff is {@code null}
     */
    public PageExecution pageRetryBackoff(Backoff pageRetryBackoff) {
        return new PageExecution(maxConcurrency, requestsPerSecond, retryScope, checkpointEvery, pageMaxRetries,
                Optional.of(Objects.requireNonNull(pageRetryBackoff, "pageRetryBackoff")));
    }

    boolean isEmpty() {
        return maxConcurrency.isEmpty() && requestsPerSecond.isEmpty() && retryScope.isEmpty()
                && checkpointEvery.isEmpty() && pageMaxRetries.isEmpty() && pageRetryBackoff.isEmpty();
    }

    boolean isComplete() {
        return maxConcurrency.isPresent() && requestsPerSecond.isPresent() && retryScope.isPresent()
                && checkpointEvery.isPresent() && pageMaxRetries.isPresent() && pageRetryBackoff.isPresent();
    }

    private static void requirePositive(String what, OptionalInt value) {
        value.ifPresent(number -> {
            if (number < 1) {
                throw new IllegalArgumentException("the " + what + " " + number + " is not positive");
            }
        });
    }
}
