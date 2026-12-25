package dev.brokoli.pipeline;

import java.util.Objects;
import java.util.Optional;

/**
 * The options of a {@code condition} node, which routes its input's rows down one of two branches by an expression
 * such as {@code row_count > 0}:
 *
 * <pre>{@code
 * Condition.options().expression("row_count > 0")
 * }</pre>
 *
 * <p>A blank expression is refused once the node routes a branch, as in the Python SDK, and
 * {@link Pipeline#validate()} reports it where the server refuses it; the server runs the expressions its condition
 * language supports and refuses others when the pipeline is deployed. A {@code condition}
 * has no retries, timeout or pool, as in the Python SDK.
 *
 * @param expression the expression, empty unless set
 * @param nodeKey the node's id, instead of the one made from its name, unless empty
 */
public record Condition(String expression, Optional<String> nodeKey) {

    /**
     * Creates the options.
     *
     * @param expression the expression
     * @param nodeKey the node's id, unless empty
     * @throws IllegalArgumentException if the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if a value is {@code null}
     */
    public Condition {
        Objects.requireNonNull(expression, "expression");
        Objects.requireNonNull(nodeKey, "nodeKey");
        nodeKey.ifPresent(NodeOptions.defaults()::nodeKey);
    }

    /**
     * The default options: no expression and no node key.
     *
     * @return the default options
     */
    public static Condition options() {
        return new Condition("", Optional.empty());
    }

    /**
     * These options with another expression.
     *
     * @param expression the expression, such as {@code row_count > 0}
     * @return the new options
     * @throws NullPointerException if the expression is {@code null}
     */
    public Condition expression(String expression) {
        return new Condition(expression, nodeKey);
    }

    /**
     * These options with a node key, the node's id instead of the one made from its name.
     *
     * @param nodeKey the id, such as {@code "gate"}
     * @return the new options
     * @throws IllegalArgumentException if the node key does not match {@code [a-z][a-z0-9_-]{0,63}}
     * @throws NullPointerException if the node key is {@code null}
     */
    public Condition nodeKey(String nodeKey) {
        return new Condition(expression, Optional.of(Objects.requireNonNull(nodeKey, "nodeKey")));
    }

    NodeOptions node() {
        return nodeKey.map(NodeOptions.defaults()::nodeKey).orElseGet(NodeOptions::defaults);
    }
}
