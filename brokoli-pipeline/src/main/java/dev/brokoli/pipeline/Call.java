package dev.brokoli.pipeline;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The options of a {@code call} node, which runs another pipeline as a step and continues when that run has
 * succeeded. Start from the pipeline to run, which the server needs, and change what differs:
 *
 * <pre>{@code
 * Call.pipeline("load-orders").params(Map.of("day", "${run.date}", "batch", 20261014))
 * }</pre>
 *
 * <p>The called pipeline has a run of its own. The node waits for it, and fails when that run fails, is cancelled or
 * has not finished after 24 hours. Its output is one row with the columns {@code child_run_id}, {@code pipeline_id} and
 * {@code status}, and not the data of the called pipeline.
 *
 * <p>The called pipeline must be in the same workspace. A server older than 0.31.0 finds it only by the id the server
 * gave it, and one older than 0.26.0 refuses a {@code call}.
 *
 * <p>In a {@link Group} each item has a called run of its own. This needs a server 0.33.0 or newer: on an older one
 * the run fails once the called pipeline has finished.
 *
 * <p>A retry runs the called pipeline again, each time as a new run with 24 hours of its own. This needs a server
 * v0.37.0 or newer: on an older one each retry fails at once, with the run that had failed before. A {@code call} has
 * no timeout or pool, as in the Python SDK.
 *
 * @param pipelineId the id of the pipeline to run
 * @param params the text of each parameter by name, which the called pipeline reads as {@code ${param.day}}, none
 *        unless set
 * @param nodeKey the node's id, instead of the one made from its name, unless empty
 * @param retries how many times the server runs the called pipeline again after its run fails, if set
 * @param retryBackoff how the server spaces the retries, written only with {@code retries}
 * @param retryDelay the delay before the first retry, written in milliseconds, if set
 */
public record Call(String pipelineId, Map<String, String> params, Optional<String> nodeKey, OptionalInt retries,
        Backoff retryBackoff, Optional<Duration> retryDelay) {

    /**
     * Creates the options, with a copy of the parameters.
     *
     * @param pipelineId the id of the pipeline to run
     * @param params the text of each parameter by name
     * @param nodeKey the node's id, if set
     * @param retries how many times the called pipeline is run again, if set
     * @param retryBackoff how the retries are spaced
     * @param retryDelay the delay before the first retry, if set
     * @throws IllegalArgumentException if the pipeline's id is empty, the node key does not match
     *         {@code [a-z][a-z0-9_-]{0,63}}, the retries or the delay is negative, or the delay is not a whole
     *         number of milliseconds
     * @throws NullPointerException if a value, or a name or text in the parameters, is {@code null}
     */
    public Call {
        Objects.requireNonNull(pipelineId, "pipelineId");
        params = Map.copyOf(params);
        if (pipelineId.isEmpty()) {
            throw new IllegalArgumentException("a call needs the id of the pipeline to run");
        }
        nodeOptions(nodeKey, retries, retryBackoff, retryDelay);
    }

    /**
     * The options of a call of the pipeline with this id.
     *
     * @param pipelineId the pipeline's id, such as {@code "load-orders"}
     * @return the options
     * @throws IllegalArgumentException if the id is empty
     * @throws NullPointerException if the id is {@code null}
     */
    public static Call pipeline(String pipelineId) {
        return new Call(pipelineId, Map.of(), Optional.empty(), OptionalInt.empty(), Backoff.EXPONENTIAL,
                Optional.empty());
    }

    /**
     * The options of a call of a pipeline built here, by its id. The called pipeline is deployed on its own.
     *
     * @param pipeline the pipeline to run
     * @return the options
     * @throws IllegalArgumentException if the pipeline's id is empty
     * @throws NullPointerException if the pipeline is {@code null}
     */
    public static Call pipeline(Pipeline pipeline) {
        return pipeline(pipeline.pipelineId());
    }

    /**
     * These options with the parameters of the called pipeline's run, in place of any set before. The server passes
     * each one as text: a {@link String} as it is, and any other value as the Python SDK writes it, in JSON, such as
     * {@code 20261014} as {@code "20261014"} and {@code true} as {@code "true"}. The keys of a {@link Map} are sorted.
     *
     * @param params the values by name, each {@code null}, a {@link String}, a {@link Boolean}, an {@link Integer}, a
     *        {@link Long}, a {@link java.math.BigInteger}, a finite {@link Double}, a {@link java.util.List} or a
     *        {@link Map} with {@link String} keys
     * @return the new options
     * @throws PipelineException if a value has no JSON form
     * @throws NullPointerException if the parameters are, or a name is, {@code null}
     */
    public Call params(Map<String, ?> params) {
        return new Call(pipelineId, TextParams.of(params), nodeKey, retries, retryBackoff, retryDelay);
    }

    /**
     * These options with a node key, the node's id instead of the one made from its name.
     *
     * @param nodeKey the id, such as {@code "load-orders"}
     * @return the new options
     * @throws IllegalArgumentException if the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if the node key is {@code null}
     */
    public Call nodeKey(String nodeKey) {
        return new Call(pipelineId, params, Optional.of(Objects.requireNonNull(nodeKey, "nodeKey")), retries,
                retryBackoff, retryDelay);
    }

    /**
     * These options with retries spaced by {@link Backoff#EXPONENTIAL}. They need a server v0.37.0 or newer.
     *
     * @param retries how many times the server runs the called pipeline again after its run fails
     * @return the new options
     * @throws IllegalArgumentException if the retries are negative
     */
    public Call retries(int retries) {
        return retries(retries, Backoff.EXPONENTIAL);
    }

    /**
     * These options with retries spaced by {@code backoff}. They need a server v0.37.0 or newer.
     *
     * @param retries how many times the server runs the called pipeline again after its run fails
     * @param backoff how the server spaces the retries
     * @return the new options
     * @throws IllegalArgumentException if the retries are negative
     * @throws NullPointerException if the backoff is {@code null}
     */
    public Call retries(int retries, Backoff backoff) {
        return new Call(pipelineId, params, nodeKey, OptionalInt.of(retries), backoff, retryDelay);
    }

    /**
     * These options with a delay before the first retry.
     *
     * @param retryDelay the delay, a whole number of milliseconds
     * @return the new options
     * @throws IllegalArgumentException if the delay is negative or not a whole number of milliseconds
     * @throws NullPointerException if the delay is {@code null}
     */
    public Call retryDelay(Duration retryDelay) {
        return new Call(pipelineId, params, nodeKey, retries, retryBackoff,
                Optional.of(Objects.requireNonNull(retryDelay, "retryDelay")));
    }

    NodeOptions node() {
        return nodeOptions(nodeKey, retries, retryBackoff, retryDelay);
    }

    private static NodeOptions nodeOptions(Optional<String> nodeKey, OptionalInt retries, Backoff retryBackoff,
            Optional<Duration> retryDelay) {
        return new NodeOptions(nodeKey, retries, retryBackoff, retryDelay, Optional.empty(), Optional.empty());
    }
}
