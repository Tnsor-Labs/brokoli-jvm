package dev.brokoli.pipeline;

import java.util.Optional;

/**
 * A node of a pipeline, returned by the method of {@link Pipeline} that added it. {@link #then(NodeRef)} draws an
 * edge from it to another node of the same pipeline, and {@link #output(String)} names one output of a task that has
 * several.
 */
public class NodeRef {

    private final String nodeId;
    private final Pipeline pipeline;
    private final Optional<String> port;

    NodeRef(String nodeId, Pipeline pipeline) {
        this(nodeId, pipeline, Optional.empty());
    }

    NodeRef(String nodeId, Pipeline pipeline, Optional<String> port) {
        this.nodeId = nodeId;
        this.pipeline = pipeline;
        this.port = port;
    }

    /**
     * The node's id in the pipeline IR, made from its name as the Python SDK makes it.
     *
     * @return the id, such as {@code "read_1"}
     */
    public String nodeId() {
        return nodeId;
    }

    /**
     * One output of this node, for a task whose method returns a record. It goes wherever a node goes as an input, and
     * {@link #then(NodeRef)} draws an edge from it:
     *
     * <pre>{@code
     * NodeRef parts = p.task(Payments.class, "split", payments);
     * parts.output("refunds").then(p.sinkDb("Refunds", SinkDb.options().connId("shop").table("refunds")));
     * p.task(Payments.class, "report", parts.output("orders"), parts.output("refunds"));
     * }</pre>
     *
     * <p>Rows go into any node that reads rows. One value and a file go into the input of a task that takes them, and
     * the server refuses them in a sink or a transform when the pipeline is saved. Every other node has one output,
     * {@code "result"}, which needs no name. A server older than 0.37.0 refuses an edge from a named output.
     *
     * @param name the name of the record component, such as {@code "refunds"}
     * @return this node's output of that name
     * @throws PipelineException if the node has no output of that name
     * @throws NullPointerException if the name is {@code null}
     */
    public NodeRef output(String name) {
        return pipeline.output(this, name);
    }

    /**
     * Draws an edge from this node to another, so the other node reads this node's output. A {@code call} reads no
     * output: an edge into one only makes it start after this node has succeeded, and a server older than 0.32.0
     * refuses it. Drawing the same edge twice draws it once.
     *
     * @param target the node to draw the edge to
     * @param <T> the kind of node
     * @return the target, so edges can be drawn in a chain: {@code read.then(clean).then(write)}
     * @throws PipelineException if the target belongs to another pipeline, this node is a condition that routes
     *         branches, which only {@link ConditionRef#when(NodeRef)} and {@link ConditionRef#otherwise(NodeRef)} draw
     *         edges from, the edge would put one condition that routes branches upstream or downstream of another
     *         condition, or the server refuses the edge: this node is a sink, a notify or a migrate, the target is a
     *         source, a dbt or a migrate that does not run once per item of this node, the target is this node or
     *         reaches it, so the edge would close a cycle, or the two nodes are not in the same {@link Group}, or not
     *         both outside every group; or this node is a task with several outputs and the edge names none of them;
     *         or this is a named output and the target runs once per item; or the target is a task with several
     *         inputs, which are given when it is added, or a task whose input another node goes into; or the target is
     *         a join that has its two inputs, or a condition, a contract_gate or an apply_pipelines that has its one
     *         input, unless it is in a group: there the branches of a condition can meet in it, and adding the group
     *         refuses the input too many if the group has no branch
     */
    public <T extends NodeRef> T then(T target) {
        pipeline.edge(this, target);
        return target;
    }

    Pipeline pipeline() {
        return pipeline;
    }

    Optional<String> port() {
        return port;
    }

    boolean isSameOutputAs(NodeRef other) {
        return nodeId.equals(other.nodeId) && port.equals(other.port);
    }
}
