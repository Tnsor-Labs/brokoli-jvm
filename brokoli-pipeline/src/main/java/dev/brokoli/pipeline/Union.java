package dev.brokoli.pipeline;

import java.util.Objects;
import java.util.Optional;

/**
 * The options of a {@code union} node, which appends the rows of two or more datasets into one. A {@code union} has
 * no retries, timeout or pool, as in the Python SDK.
 *
 * @param nodeKey the node's id, instead of the one made from its name, unless empty
 */
public record Union(Optional<String> nodeKey) {

    /**
     * Creates the options.
     *
     * @param nodeKey the node's id, unless empty
     * @throws IllegalArgumentException if the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if the node key is {@code null}
     */
    public Union {
        Objects.requireNonNull(nodeKey, "nodeKey");
        nodeKey.ifPresent(NodeOptions.defaults()::nodeKey);
    }

    /**
     * The default options: no node key.
     *
     * @return the default options
     */
    public static Union options() {
        return new Union(Optional.empty());
    }

    /**
     * These options with a node key, the node's id instead of the one made from its name.
     *
     * @param nodeKey the id, such as {@code "merge"}
     * @return the new options
     * @throws IllegalArgumentException if the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if the node key is {@code null}
     */
    public Union nodeKey(String nodeKey) {
        return new Union(Optional.of(Objects.requireNonNull(nodeKey, "nodeKey")));
    }

    NodeOptions node() {
        return nodeKey.map(NodeOptions.defaults()::nodeKey).orElseGet(NodeOptions::defaults);
    }
}
