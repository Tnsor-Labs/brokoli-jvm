package dev.brokoli.pipeline;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The options of a {@code wait} node, which parks the run without holding a run slot until its condition holds,
 * then passes its input through unchanged. Start from the factory of the condition, which takes what the server
 * needs for it, and change what differs:
 *
 * <pre>{@code
 * Wait.fileExists("/data/exports/*.csv").pollInterval(Duration.ofMinutes(5)).timeout(Duration.ofHours(4))
 * }</pre>
 *
 * <p>The server checks the condition every poll interval, 30 seconds unless set, and fails the node once the timeout
 * passes, 6 hours unless set. A duration is a {@link Duration}, written as the Python SDK writes a number of
 * seconds, such as {@code "300s"} or {@code "500ms"}, or a Go duration such as {@code "4h"}, written as given. A
 * {@code wait} has no retries or pool, as in the Python SDK.
 *
 * <p>In a {@link Group} a {@code wait} holds back only its own item. This needs a server 0.33.0 or newer: on an older
 * one the run fails when it goes on after the wait.
 *
 * @param condition what the node waits for
 * @param path the path or glob a {@link WaitCondition#FILE_EXISTS} wait looks for
 * @param url the URL an {@link WaitCondition#HTTP} wait requests
 * @param expectStatus the status an {@link WaitCondition#HTTP} wait expects, 200 on the server unless set
 * @param offset the Go duration added to the end of the data interval, which the server reads for an
 *        {@link WaitCondition#INTERVAL_ELAPSED} wait
 * @param pipelineId the id of the pipeline a {@link WaitCondition#PIPELINE} wait waits for
 * @param pollInterval the Go duration between two checks, unless empty
 * @param timeout the Go duration after which the node fails, unless empty
 * @param nodeKey the node's id, instead of the one made from its name, unless empty
 */
public record Wait(WaitCondition condition, Optional<String> path, Optional<String> url, OptionalInt expectStatus,
        Optional<String> offset, Optional<String> pipelineId, Optional<String> pollInterval, Optional<String> timeout,
        Optional<String> nodeKey) {

    private static final int MIN_STATUS = 100;
    private static final int MAX_STATUS = 599;

    /**
     * Creates the options.
     *
     * @param condition what the node waits for
     * @param path the path or glob, if set
     * @param url the URL, if set
     * @param expectStatus the expected status, if set
     * @param offset the offset, if set
     * @param pipelineId the pipeline's id, if set
     * @param pollInterval the poll interval, if set
     * @param timeout the timeout, if set
     * @param nodeKey the node's id, if set
     * @throws IllegalArgumentException if the condition's path, URL or pipeline id is missing or empty, one of them
     *         or an expected status is set for another condition, the expected status is not between 100 and 599, a
     *         duration is not a Go duration, the poll interval or the timeout is not positive, or the node key does
     *         not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if a value is {@code null}
     */
    public Wait {
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(expectStatus, "expectStatus");
        Objects.requireNonNull(offset, "offset");
        Objects.requireNonNull(pipelineId, "pipelineId");
        Objects.requireNonNull(pollInterval, "pollInterval");
        Objects.requireNonNull(timeout, "timeout");
        Objects.requireNonNull(nodeKey, "nodeKey");
        requireFor(condition, WaitCondition.FILE_EXISTS, "path", path);
        requireFor(condition, WaitCondition.HTTP, "url", url);
        requireFor(condition, WaitCondition.PIPELINE, "pipeline id", pipelineId);
        expectStatus.ifPresent(status -> {
            if (condition != WaitCondition.HTTP) {
                throw new IllegalArgumentException("the expected status " + status + " is only read by an http wait,"
                        + " but the condition is " + condition.irValue());
            }
            if (status < MIN_STATUS || status > MAX_STATUS) {
                throw new IllegalArgumentException("the expected status " + status + " is not between 100 and 599");
            }
        });
        offset.ifPresent(duration -> GoDurations.requireSyntax("offset", duration));
        pollInterval.ifPresent(duration -> GoDurations.requirePositive("poll interval", duration));
        timeout.ifPresent(duration -> GoDurations.requirePositive("timeout", duration));
        nodeKey.ifPresent(NodeOptions.defaults()::nodeKey);
    }

    /**
     * The options of a wait for a path or glob to match something.
     *
     * @param path the path or glob, in a data directory the server allows, such as {@code "/data/exports/*.csv"}
     * @return the options
     * @throws IllegalArgumentException if the path is empty
     * @throws NullPointerException if the path is {@code null}
     */
    public static Wait fileExists(String path) {
        return of(WaitCondition.FILE_EXISTS, Optional.of(Objects.requireNonNull(path, "path")), Optional.empty(),
                Optional.empty());
    }

    /**
     * The options of a wait for a {@code GET} of a URL to return the expected status.
     *
     * @param url the URL, such as {@code "https://api.example.com/ready"}
     * @return the options
     * @throws IllegalArgumentException if the URL is empty
     * @throws NullPointerException if the URL is {@code null}
     */
    public static Wait http(String url) {
        return of(WaitCondition.HTTP, Optional.empty(), Optional.of(Objects.requireNonNull(url, "url")),
                Optional.empty());
    }

    /**
     * The options of a wait for the run's data interval to end.
     *
     * @return the options
     */
    public static Wait intervalElapsed() {
        return of(WaitCondition.INTERVAL_ELAPSED, Optional.empty(), Optional.empty(), Optional.empty());
    }

    /**
     * The options of a wait for the latest run of another pipeline to succeed.
     *
     * @param pipelineId the other pipeline's id, such as {@code "nightly"}
     * @return the options
     * @throws IllegalArgumentException if the id is empty
     * @throws NullPointerException if the id is {@code null}
     */
    public static Wait pipeline(String pipelineId) {
        return of(WaitCondition.PIPELINE, Optional.empty(), Optional.empty(),
                Optional.of(Objects.requireNonNull(pipelineId, "pipelineId")));
    }

    /**
     * These options with the status an {@code http} wait expects.
     *
     * @param expectStatus the status, such as {@code 204}
     * @return the new options
     * @throws IllegalArgumentException if the wait is not an {@code http} wait, or the status is not between 100 and
     *         599
     */
    public Wait expectStatus(int expectStatus) {
        return new Wait(condition, path, url, OptionalInt.of(expectStatus), offset, pipelineId, pollInterval, timeout,
                nodeKey);
    }

    /**
     * These options with an offset added to the end of the data interval, which the server reads for an
     * {@code interval_elapsed} wait.
     *
     * @param offset the offset, which may be zero or negative, in whole milliseconds
     * @return the new options
     * @throws IllegalArgumentException if the offset is not a whole number of milliseconds
     * @throws NullPointerException if the offset is {@code null}
     */
    public Wait offset(Duration offset) {
        return offset(GoDurations.of("offset", Objects.requireNonNull(offset, "offset")));
    }

    /**
     * These options with an offset added to the end of the data interval, as a Go duration.
     *
     * @param offset the offset, such as {@code "30m"} or {@code "-1h"}
     * @return the new options
     * @throws IllegalArgumentException if the offset is not a Go duration
     * @throws NullPointerException if the offset is {@code null}
     */
    public Wait offset(String offset) {
        return new Wait(condition, path, url, expectStatus, Optional.of(Objects.requireNonNull(offset, "offset")),
                pipelineId, pollInterval, timeout, nodeKey);
    }

    /**
     * These options with another time between two checks.
     *
     * @param pollInterval the time, positive and in whole milliseconds
     * @return the new options
     * @throws IllegalArgumentException if the time is not positive or not a whole number of milliseconds
     * @throws NullPointerException if the time is {@code null}
     */
    public Wait pollInterval(Duration pollInterval) {
        return pollInterval(GoDurations.of("poll interval", Objects.requireNonNull(pollInterval, "pollInterval")));
    }

    /**
     * These options with another time between two checks, as a Go duration.
     *
     * @param pollInterval the time, such as {@code "5m"}
     * @return the new options
     * @throws IllegalArgumentException if the time is not a positive Go duration
     * @throws NullPointerException if the time is {@code null}
     */
    public Wait pollInterval(String pollInterval) {
        return new Wait(condition, path, url, expectStatus, offset, pipelineId,
                Optional.of(Objects.requireNonNull(pollInterval, "pollInterval")), timeout, nodeKey);
    }

    /**
     * These options with another time after which the node fails.
     *
     * @param timeout the time, positive and in whole milliseconds
     * @return the new options
     * @throws IllegalArgumentException if the time is not positive or not a whole number of milliseconds
     * @throws NullPointerException if the time is {@code null}
     */
    public Wait timeout(Duration timeout) {
        return timeout(GoDurations.of("timeout", Objects.requireNonNull(timeout, "timeout")));
    }

    /**
     * These options with another time after which the node fails, as a Go duration.
     *
     * @param timeout the time, such as {@code "4h"}
     * @return the new options
     * @throws IllegalArgumentException if the time is not a positive Go duration
     * @throws NullPointerException if the time is {@code null}
     */
    public Wait timeout(String timeout) {
        return new Wait(condition, path, url, expectStatus, offset, pipelineId, pollInterval,
                Optional.of(Objects.requireNonNull(timeout, "timeout")), nodeKey);
    }

    /**
     * These options with a node key, the node's id instead of the one made from its name.
     *
     * @param nodeKey the id, such as {@code "export-landed"}
     * @return the new options
     * @throws IllegalArgumentException if the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if the node key is {@code null}
     */
    public Wait nodeKey(String nodeKey) {
        return new Wait(condition, path, url, expectStatus, offset, pipelineId, pollInterval, timeout,
                Optional.of(Objects.requireNonNull(nodeKey, "nodeKey")));
    }

    NodeOptions node() {
        return nodeKey.map(NodeOptions.defaults()::nodeKey).orElseGet(NodeOptions::defaults);
    }

    private static Wait of(WaitCondition condition, Optional<String> path, Optional<String> url,
            Optional<String> pipelineId) {
        return new Wait(condition, path, url, OptionalInt.empty(), Optional.empty(), pipelineId, Optional.empty(),
                Optional.empty(), Optional.empty());
    }

    private static void requireFor(WaitCondition condition, WaitCondition owner, String what, Optional<String> value) {
        if (condition == owner && value.filter(set -> !set.isEmpty()).isEmpty()) {
            throw new IllegalArgumentException(named(owner) + " wait needs a " + what);
        }
        if (condition != owner && value.isPresent()) {
            throw new IllegalArgumentException("the " + what + " " + value.get() + " is only read by "
                    + named(owner) + " wait, but the condition is " + condition.irValue());
        }
    }

    private static String named(WaitCondition condition) {
        return (condition == WaitCondition.HTTP ? "an " : "a ") + condition.irValue();
    }
}
