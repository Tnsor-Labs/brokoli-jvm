package dev.brokoli.pipeline;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The options of an {@code apply_pipelines} node, which creates, updates and retires pipelines to match the
 * definitions in its input. Start from {@link #options()} and change what differs:
 *
 * <pre>{@code
 * ApplyPipelines.options().apply(ApplyMode.AUTO).maxPipelines(200)
 * }</pre>
 *
 * <p>An {@code apply_pipelines} has no retries, timeout or pool, as in the Python SDK.
 *
 * @param apply who applies the changes, {@link ApplyMode#REVIEW} unless set
 * @param maxPipelines the most pipelines the input may define, if set; the server's default is 100
 * @param maxNodes the most nodes each pipeline may have, those in groups included, if set; the server's default is 500
 * @param allowEmpty whether an input with no rows is accepted, if set
 * @param runOnInputChange whether the pipeline also runs when another one writes what it reads, if set
 * @param nodeKey the node's id, instead of the one made from its name, unless empty
 */
public record ApplyPipelines(ApplyMode apply, OptionalInt maxPipelines, OptionalInt maxNodes,
        Optional<Boolean> allowEmpty, Optional<Boolean> runOnInputChange, Optional<String> nodeKey) {

    private static final int PIPELINES_LIMIT = 1000;
    private static final int NODES_LIMIT = 500;

    /**
     * Creates the options.
     *
     * @param apply who applies the changes
     * @param maxPipelines the most pipelines the input may define, if set
     * @param maxNodes the most nodes each pipeline may have, if set
     * @param allowEmpty whether an input with no rows is accepted, if set
     * @param runOnInputChange whether the pipeline also runs when another one writes what it reads, if set
     * @param nodeKey the node's id, unless empty
     * @throws IllegalArgumentException if the max pipelines is not from 1 to 1000 or the max nodes is not from 1 to
     *         500, which the server refuses, or the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if a value is {@code null}
     */
    public ApplyPipelines {
        Objects.requireNonNull(apply, "apply");
        Objects.requireNonNull(maxPipelines, "maxPipelines");
        Objects.requireNonNull(maxNodes, "maxNodes");
        Objects.requireNonNull(allowEmpty, "allowEmpty");
        Objects.requireNonNull(runOnInputChange, "runOnInputChange");
        Objects.requireNonNull(nodeKey, "nodeKey");
        maxPipelines.ifPresent(count -> requireInRange("max pipelines", count, PIPELINES_LIMIT));
        maxNodes.ifPresent(count -> requireInRange("max nodes", count, NODES_LIMIT));
        nodeKey.ifPresent(NodeOptions.defaults()::nodeKey);
    }

    /**
     * The default options: {@link ApplyMode#REVIEW}, the server's limits, no empty input, no run when the input
     * changes and no node key.
     *
     * @return the default options
     */
    public static ApplyPipelines options() {
        return new ApplyPipelines(ApplyMode.REVIEW, OptionalInt.empty(), OptionalInt.empty(), Optional.empty(),
                Optional.empty(), Optional.empty());
    }

    /**
     * These options with who applies the changes. A pipeline the input no longer defines is paused and kept in both
     * modes.
     *
     * @param apply who applies the changes
     * @return the new options
     * @throws NullPointerException if the mode is {@code null}
     */
    public ApplyPipelines apply(ApplyMode apply) {
        return new ApplyPipelines(apply, maxPipelines, maxNodes, allowEmpty, runOnInputChange, nodeKey);
    }

    /**
     * These options with the most pipelines the input may define. A run whose input defines more fails and changes
     * nothing.
     *
     * @param maxPipelines the most pipelines, from 1 to 1000
     * @return the new options
     * @throws IllegalArgumentException if the number is not from 1 to 1000, which the server refuses
     */
    public ApplyPipelines maxPipelines(int maxPipelines) {
        return new ApplyPipelines(apply, OptionalInt.of(maxPipelines), maxNodes, allowEmpty, runOnInputChange, nodeKey);
    }

    /**
     * These options with the most nodes each pipeline may have, those in groups included. A run whose input defines a
     * larger pipeline fails and changes nothing.
     *
     * @param maxNodes the most nodes, from 1 to 500
     * @return the new options
     * @throws IllegalArgumentException if the number is not from 1 to 500, which the server refuses
     */
    public ApplyPipelines maxNodes(int maxNodes) {
        return new ApplyPipelines(apply, maxPipelines, OptionalInt.of(maxNodes), allowEmpty, runOnInputChange, nodeKey);
    }

    /**
     * These options with whether an input with no rows is accepted, which retires every pipeline the node has made.
     * Unless it is, such a run fails, because an empty input usually means its source is broken.
     *
     * @param allowEmpty whether an input with no rows is accepted
     * @return the new options
     */
    public ApplyPipelines allowEmpty(boolean allowEmpty) {
        return new ApplyPipelines(apply, maxPipelines, maxNodes, Optional.of(allowEmpty), runOnInputChange, nodeKey);
    }

    /**
     * These options with whether the pipeline also runs each time another pipeline of its workspace writes a file or a
     * table that it reads. The server refuses this for a pipeline that reads neither.
     *
     * @param runOnInputChange whether the pipeline runs when its input changes
     * @return the new options
     */
    public ApplyPipelines runOnInputChange(boolean runOnInputChange) {
        return new ApplyPipelines(apply, maxPipelines, maxNodes, allowEmpty, Optional.of(runOnInputChange), nodeKey);
    }

    /**
     * These options with a node key, the node's id instead of the one made from its name.
     *
     * @param nodeKey the id, such as {@code "apply"}
     * @return the new options
     * @throws IllegalArgumentException if the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if the node key is {@code null}
     */
    public ApplyPipelines nodeKey(String nodeKey) {
        return new ApplyPipelines(apply, maxPipelines, maxNodes, allowEmpty, runOnInputChange,
                Optional.of(Objects.requireNonNull(nodeKey, "nodeKey")));
    }

    NodeOptions node() {
        return nodeKey.map(NodeOptions.defaults()::nodeKey).orElseGet(NodeOptions::defaults);
    }

    private static void requireInRange(String what, int count, int limit) {
        if (count < 1 || count > limit) {
            throw new IllegalArgumentException(what + " " + count + " is not from 1 to " + limit
                    + ", which the server takes");
        }
    }
}
