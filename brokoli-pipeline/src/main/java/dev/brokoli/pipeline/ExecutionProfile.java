package dev.brokoli.pipeline;

import java.util.Objects;

/**
 * A named set of values for how a {@code source_api} node runs its requests: its timeout and retries, how many
 * requests run at once, how many go out in a second, how often the node saves where it is and how a page is
 * retried. Start from the profile that fits and change what differs:
 *
 * <pre>{@code
 * SourceApi.options()
 *         .url("https://api.example.com/items")
 *         .pagination(Pagination.offset(100))
 *         .profile(ExecutionProfile.publicApiSafe().requestsPerSecond(5))
 * }</pre>
 *
 * <p>The node's config holds every value of the profile, and its name. A value set on the node, such as
 * {@code retries} or {@code timeout}, and one set on the pagination's {@link PageExecution} win over the profile's,
 * whichever is set first.
 *
 * <p>Every profile has a timeout of 30 seconds, an exponential backoff and {@link RetryScope#PAGE}. The rest is:
 *
 * <table>
 * <caption>The values of each profile</caption>
 * <tr><th>value</th><th>{@link #publicApiSafe()}</th><th>{@link #highThroughput(double)}</th>
 * <th>{@link #strict()}</th></tr>
 * <tr><td>requests per second</td><td>2</td><td>as given</td><td>1</td></tr>
 * <tr><td>max concurrency</td><td>2</td><td>8</td><td>1</td></tr>
 * <tr><td>checkpoint every</td><td>10 pages</td><td>25 pages</td><td>10 pages</td></tr>
 * <tr><td>retries of the node and of a page</td><td>3</td><td>2</td><td>2</td></tr>
 * <tr><td>retry delay</td><td>1 second</td><td>500 milliseconds</td><td>1 second</td></tr>
 * </table>
 *
 * @param kind which profile it is
 * @param execution how the node runs its requests while it pages, with every value set
 */
public record ExecutionProfile(ProfileKind kind, PageExecution execution) {

    private static final double PUBLIC_API_REQUESTS_PER_SECOND = 2;
    private static final int PUBLIC_API_CONCURRENCY = 2;
    private static final int PUBLIC_API_CHECKPOINT = 10;
    private static final int HIGH_THROUGHPUT_CONCURRENCY = 8;
    private static final int HIGH_THROUGHPUT_CHECKPOINT = 25;
    private static final double STRICT_REQUESTS_PER_SECOND = 1;
    private static final int STRICT_CONCURRENCY = 1;
    private static final int STRICT_CHECKPOINT = 10;

    /**
     * Creates the profile.
     *
     * @param kind which profile it is
     * @param execution how the node runs its requests while it pages
     * @throws IllegalArgumentException if a value of the execution is not set, which the server refuses in a profile
     * @throws NullPointerException if a value is {@code null}
     */
    public ExecutionProfile {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(execution, "execution");
        if (!execution.isComplete()) {
            throw new IllegalArgumentException("the " + kind.irValue() + " profile does not set every value of its"
                    + " execution, which the server refuses: " + execution);
        }
    }

    /**
     * A profile for an API that is open to everyone: at most 2 requests at once and 2 in a second, a checkpoint
     * every 10 pages, and 3 retries.
     *
     * @return the profile
     */
    public static ExecutionProfile publicApiSafe() {
        return of(ProfileKind.PUBLIC_API_SAFE, PUBLIC_API_REQUESTS_PER_SECOND, PUBLIC_API_CONCURRENCY,
                PUBLIC_API_CHECKPOINT);
    }

    /**
     * A profile that reads faster: at most 8 requests at once, a checkpoint every 25 pages, and 2 retries. The rate
     * has no default, since only the caller knows what the API allows.
     *
     * @param requestsPerSecond the most requests the node sends in a second, such as {@code 20}
     * @return the profile
     * @throws IllegalArgumentException if the rate is not a positive finite number
     */
    public static ExecutionProfile highThroughput(double requestsPerSecond) {
        return of(ProfileKind.HIGH_THROUGHPUT, requestsPerSecond, HIGH_THROUGHPUT_CONCURRENCY,
                HIGH_THROUGHPUT_CHECKPOINT);
    }

    /**
     * A profile that fails the run when a setting would have no effect, where the server only logs a warning for
     * the others: 1 request at a time and in a second, a checkpoint every 10 pages, and 2 retries. It needs a
     * pagination. Only an {@code offset} or a {@code numbered} one can run more than 1 request at once. The others
     * need a server 0.34.2 or newer: an older one takes the pipeline, and then every run fails.
     *
     * @return the profile
     */
    public static ExecutionProfile strict() {
        return of(ProfileKind.STRICT, STRICT_REQUESTS_PER_SECOND, STRICT_CONCURRENCY, STRICT_CHECKPOINT);
    }

    /**
     * This profile with another limit on the requests the node sends in a second.
     *
     * @param requestsPerSecond the limit, such as {@code 5}
     * @return the new profile
     * @throws IllegalArgumentException if the limit is not a positive finite number
     */
    public ExecutionProfile requestsPerSecond(double requestsPerSecond) {
        return new ExecutionProfile(kind, execution.requestsPerSecond(requestsPerSecond));
    }

    /**
     * This profile with another number of requests the node runs at once.
     *
     * @param maxConcurrency the number, such as {@code 4}
     * @return the new profile
     * @throws IllegalArgumentException if the number is not positive
     */
    public ExecutionProfile maxConcurrency(int maxConcurrency) {
        return new ExecutionProfile(kind, execution.maxConcurrency(maxConcurrency));
    }

    /**
     * This profile with another number of pages after which the node saves where it is.
     *
     * @param checkpointEvery the number of pages, such as {@code 50}
     * @return the new profile
     * @throws IllegalArgumentException if the number is not positive
     */
    public ExecutionProfile checkpointEvery(int checkpointEvery) {
        return new ExecutionProfile(kind, execution.checkpointEvery(checkpointEvery));
    }

    private static ExecutionProfile of(ProfileKind kind, double requestsPerSecond, int maxConcurrency,
            int checkpointEvery) {
        return new ExecutionProfile(kind, PageExecution.options()
                .maxConcurrency(maxConcurrency)
                .requestsPerSecond(requestsPerSecond)
                .retryScope(RetryScope.PAGE)
                .checkpointEvery(checkpointEvery)
                .pageMaxRetries(kind.retries())
                .pageRetryBackoff(ProfileKind.RETRY_BACKOFF));
    }
}
