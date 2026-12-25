package dev.brokoli.pipeline;

import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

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
 * gave it, and one older than 0.26.0 refuses a {@code call}. In a {@link Group} the server accepts a {@code call}, but
 * up to 0.32.1 the run fails once the called pipeline has finished.
 *
 * <p>A {@code call} has no retries, timeout or pool, as in the Python SDK.
 *
 * @param pipelineId the id of the pipeline to run
 * @param params the text of each parameter by name, which the called pipeline reads as {@code ${param.day}}, none
 *        unless set
 * @param nodeKey the node's id, instead of the one made from its name, unless empty
 */
public record Call(String pipelineId, Map<String, String> params, Optional<String> nodeKey) {

    /**
     * Creates the options, with a copy of the parameters.
     *
     * @param pipelineId the id of the pipeline to run
     * @param params the text of each parameter by name
     * @param nodeKey the node's id, if set
     * @throws IllegalArgumentException if the pipeline's id is empty, or the node key does not match
     *         {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if a value, or a name or text in the parameters, is {@code null}
     */
    public Call {
        Objects.requireNonNull(pipelineId, "pipelineId");
        params = Map.copyOf(params);
        Objects.requireNonNull(nodeKey, "nodeKey");
        if (pipelineId.isEmpty()) {
            throw new IllegalArgumentException("a call needs the id of the pipeline to run");
        }
        nodeKey.ifPresent(NodeOptions.defaults()::nodeKey);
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
        return new Call(pipelineId, Map.of(), Optional.empty());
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
        Map<String, String> texts = new HashMap<>();
        params.forEach((name, value) -> texts.put(name, text(JsonValues.of("params." + name, value))));
        return new Call(pipelineId, texts, nodeKey);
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
        return new Call(pipelineId, params, Optional.of(Objects.requireNonNull(nodeKey, "nodeKey")));
    }

    NodeOptions node() {
        return nodeKey.map(NodeOptions.defaults()::nodeKey).orElseGet(NodeOptions::defaults);
    }

    private static String text(JsonNode value) {
        return value.isString() ? value.stringValue() : PythonJson.dumpsSpaced(value);
    }
}
