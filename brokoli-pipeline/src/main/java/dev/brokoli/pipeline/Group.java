package dev.brokoli.pipeline;

import java.util.Objects;
import java.util.Optional;

/**
 * The options of a {@code group} node, which runs the nodes added in its body once per item of a collection, as
 * {@link Pipeline#group(String, Group, java.util.function.Consumer)} says. A group always runs once per item, so the
 * options start from the collection:
 *
 * <pre>{@code
 * Group.options(NodeMap.over(tables).key("table_name")).collect(Collect.LIST)
 * }</pre>
 *
 * A {@code group} has no retries, timeout or pool, as in the Python SDK.
 *
 * @param map the collection the group runs once per item of, and how its items run
 * @param collect how the outputs of the runs become the group's output
 * @param nodeKey the node's id, instead of the one made from its name, unless empty
 */
public record Group(NodeMap map, Collect collect, Optional<String> nodeKey) {

    /**
     * Creates the options.
     *
     * @param map the collection and how its items run
     * @param collect how the outputs of the runs become the group's output
     * @param nodeKey the node's id, unless empty
     * @throws IllegalArgumentException if the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if a value is {@code null}
     */
    public Group {
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(collect, "collect");
        Objects.requireNonNull(nodeKey, "nodeKey");
        nodeKey.ifPresent(NodeOptions.defaults()::nodeKey);
    }

    /**
     * The options of a group that runs once per item of the map's collection, appending the outputs of the runs
     * into one dataset, {@link Collect#UNION}.
     *
     * @param map the collection and how its items run, such as {@code NodeMap.over(tables).key("table_name")}
     * @return the options
     * @throws NullPointerException if the map is {@code null}
     */
    public static Group options(NodeMap map) {
        return new Group(map, Collect.UNION, Optional.empty());
    }

    /**
     * These options with another way of making the group's output from the outputs of its runs.
     *
     * @param collect how the outputs become the group's output, such as {@link Collect#NONE}
     * @return the new options
     * @throws NullPointerException if the value is {@code null}
     */
    public Group collect(Collect collect) {
        return new Group(map, collect, nodeKey);
    }

    /**
     * These options with a node key, the node's id instead of the one made from its name.
     *
     * @param nodeKey the id, such as {@code "per_table"}
     * @return the new options
     * @throws IllegalArgumentException if the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if the node key is {@code null}
     */
    public Group nodeKey(String nodeKey) {
        return new Group(map, collect, Optional.of(Objects.requireNonNull(nodeKey, "nodeKey")));
    }

    NodeOptions node() {
        return nodeKey.map(NodeOptions.defaults()::nodeKey).orElseGet(NodeOptions::defaults);
    }
}
