package dev.brokoli.pipeline;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The options of a node that a plugin on the server provides. Start from what the node does, as the plugin declares it,
 * and the node type the plugin declares:
 *
 * <pre>{@code
 * DatasetRef orders = p.plugin("Orders", Plugin.source("source_acme", "orders").config(Map.of("region", "emea")));
 * p.plugin("Save", orders, Plugin.sink("sink_acme", "orders_copy"));
 * p.plugin("Refresh", Plugin.action("acme_refresh").config(Map.of("conn_id", "acme")));
 * }</pre>
 *
 * <p>The plugin must be installed on the server before the pipeline is deployed. The server refuses a node type that
 * neither it nor an installed plugin has.
 *
 * @param kind what the node does
 * @param type the node type the plugin declares
 * @param stream the stream of the plugin that the node reads or writes, which a source and a sink need
 * @param config the plugin's own settings, empty unless set
 * @param nodeKey the node's id, instead of the one made from its name, unless empty
 */
public record Plugin(PluginKind kind, String type, Optional<String> stream, Map<String, Object> config,
        Optional<String> nodeKey) {

    /**
     * Creates the options, with a copy of the settings.
     *
     * @param kind what the node does
     * @param type the node type the plugin declares
     * @param stream the stream of the plugin that the node reads or writes, if any
     * @param config the plugin's own settings
     * @param nodeKey the node's id, if set
     * @throws IllegalArgumentException if the type is empty or a node type of Brokoli, a source or a sink has no
     *         stream, the stream is empty, or the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if a value is {@code null}
     */
    public Plugin {
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(type, "type");
        Objects.requireNonNull(stream, "stream");
        config = Collections.unmodifiableMap(new LinkedHashMap<>(Objects.requireNonNull(config, "config")));
        Objects.requireNonNull(nodeKey, "nodeKey");
        if (type.isEmpty()) {
            throw new IllegalArgumentException("a plugin node needs the node type that the plugin declares");
        }
        if (Capabilities.isBrokolis(type)) {
            throw new IllegalArgumentException(type + " is a node type of Brokoli, not of a plugin");
        }
        if (stream.map(String::isEmpty).orElse(kind == PluginKind.SOURCE || kind == PluginKind.SINK)) {
            throw new IllegalArgumentException("the plugin node " + type + " needs the name of the plugin's stream that"
                    + " it reads or writes");
        }
        nodeKey.ifPresent(NodeOptions.defaults()::nodeKey);
    }

    /**
     * The options of a node that reads a stream of the plugin.
     *
     * @param type the node type the plugin declares, such as {@code "source_acme"}
     * @param stream the name of the stream, such as {@code "orders"}
     * @return the options
     * @throws IllegalArgumentException if the type is empty or a node type of Brokoli, or the stream is empty
     * @throws NullPointerException if a value is {@code null}
     */
    public static Plugin source(String type, String stream) {
        return new Plugin(PluginKind.SOURCE, type, Optional.of(Objects.requireNonNull(stream, "stream")), Map.of(),
                Optional.empty());
    }

    /**
     * The options of a node that writes its input to a stream of the plugin.
     *
     * @param type the node type the plugin declares, such as {@code "sink_acme"}
     * @param stream the name of the stream, such as {@code "orders"}
     * @return the options
     * @throws IllegalArgumentException if the type is empty or a node type of Brokoli, or the stream is empty
     * @throws NullPointerException if a value is {@code null}
     */
    public static Plugin sink(String type, String stream) {
        return new Plugin(PluginKind.SINK, type, Optional.of(Objects.requireNonNull(stream, "stream")), Map.of(),
                Optional.empty());
    }

    /**
     * The options of a node that makes a new output from its input. A server older than 0.33.0 runs only the sources
     * and the sinks of a plugin, and refuses a transform as an unsupported type also when the plugin is installed.
     *
     * @param type the node type the plugin declares, such as {@code "acme_clean"}
     * @return the options
     * @throws IllegalArgumentException if the type is empty or a node type of Brokoli
     * @throws NullPointerException if the type is {@code null}
     */
    public static Plugin transform(String type) {
        return new Plugin(PluginKind.TRANSFORM, type, Optional.empty(), Map.of(), Optional.empty());
    }

    /**
     * The options of a node that does something, such as starting a job in another system. It runs with or without an
     * input, so a pipeline can start with it, and it needs no edge beside other nodes. A server older than 0.34.2 knows
     * no actions, and one older than 0.37.0 refuses one with no edge beside other nodes.
     *
     * @param type the node type the plugin declares, such as {@code "acme_refresh"}
     * @return the options
     * @throws IllegalArgumentException if the type is empty or a node type of Brokoli
     * @throws NullPointerException if the type is {@code null}
     */
    public static Plugin action(String type) {
        return new Plugin(PluginKind.ACTION, type, Optional.empty(), Map.of(), Optional.empty());
    }

    /**
     * These options with the plugin's own settings, in place of any set before. The stream of a source or a sink is
     * written in place of a setting named {@code stream}.
     *
     * <p>A node type that uses the server's saved connections gets the ones named in the setting {@code conn_id} or in
     * the list {@code connections}, which needs a server 0.34.2 or newer.
     *
     * @param config the settings, whose values are {@code null}, a {@code String}, a {@code Boolean}, an
     *        {@code Integer}, a {@code Long}, a {@code BigInteger}, a finite {@code Double}, a {@code List} of such
     *        values, or a {@code Map} from {@code String} to such values
     * @return the new options
     * @throws NullPointerException if the settings are {@code null}
     */
    public Plugin config(Map<String, ?> config) {
        return new Plugin(kind, type, stream, new LinkedHashMap<>(Objects.requireNonNull(config, "config")), nodeKey);
    }

    /**
     * These options with a node key, the node's id instead of the one made from its name.
     *
     * @param nodeKey the id, such as {@code "read-orders"}
     * @return the new options
     * @throws IllegalArgumentException if the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if the node key is {@code null}
     */
    public Plugin nodeKey(String nodeKey) {
        return new Plugin(kind, type, stream, config, Optional.of(Objects.requireNonNull(nodeKey, "nodeKey")));
    }

    NodeOptions node() {
        return nodeKey.map(NodeOptions.defaults()::nodeKey).orElseGet(NodeOptions::defaults);
    }
}
