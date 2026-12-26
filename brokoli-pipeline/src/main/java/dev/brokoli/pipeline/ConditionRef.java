package dev.brokoli.pipeline;

/**
 * A {@code condition} node, returned by {@link Pipeline#conditionNode(String, NodeRef, Condition)}. Its input's rows
 * go down the branch {@link #when(NodeRef)} draws when its expression holds, and down the branch
 * {@link #otherwise(NodeRef)} draws when it does not; the server skips the nodes of the other branch:
 *
 * <pre>{@code
 * ConditionRef gate = p.conditionNode("Any Rows", rows, Condition.options().expression("row_count > 0"));
 * DatasetRef shaped = gate.when(p.transform("Shape", Transform.options().rules(rules)));
 * shaped.then(p.sinkFile("Load", SinkFile.options().path("/data/out.csv")));
 * gate.otherwise(p.notify("Nothing", Notify.webhook("https://hooks.example/x")));
 * }</pre>
 *
 * <p>A condition takes exactly one input, which is the item for a condition that is the first node of a {@link Group}.
 * Once it routes a branch, as in the Python SDK, every edge from it is a branch, and no other condition is upstream or
 * downstream of it. A pipeline whose condition routes a branch is written as IR 2.1, which core's conditional routing
 * needs.
 */
public final class ConditionRef extends NodeRef {

    ConditionRef(String nodeId, Pipeline pipeline) {
        super(nodeId, pipeline);
    }

    /**
     * Draws the branch the input's rows go down when the expression holds.
     *
     * @param target the first node of the branch, which has no input yet; chain the rest of the branch from it
     * @param <T> the kind of node
     * @return the target
     * @throws PipelineException if the target belongs to another pipeline, is a condition, already has an input,
     *         is already on the other branch, is a source, a dbt or a migrate that does not run once per item of
     *         the condition, which the server refuses an edge into, or reaches the condition, so the edge would close
     *         a cycle, or is not in the same group as the condition, or not outside every group with it; or the
     *         condition does not have exactly one input, has a blank expression, has an edge drawn with
     *         {@link #then(NodeRef)}, or another condition is upstream or downstream of it
     * @throws NullPointerException if the target is {@code null}
     */
    public <T extends NodeRef> T when(T target) {
        pipeline().branch(this, target, true);
        return target;
    }

    /**
     * Draws the branch the input's rows go down when the expression does not hold.
     *
     * @param target the first node of the branch, which has no input yet; chain the rest of the branch from it
     * @param <T> the kind of node
     * @return the target
     * @throws PipelineException if the target belongs to another pipeline, is a condition, already has an input,
     *         is already on the other branch, is a source, a dbt or a migrate that does not run once per item of
     *         the condition, which the server refuses an edge into, or reaches the condition, so the edge would close
     *         a cycle, or is not in the same group as the condition, or not outside every group with it; or the
     *         condition does not have exactly one input, has a blank expression, has an edge drawn with
     *         {@link #then(NodeRef)}, or another condition is upstream or downstream of it
     * @throws NullPointerException if the target is {@code null}
     */
    public <T extends NodeRef> T otherwise(T target) {
        pipeline().branch(this, target, false);
        return target;
    }
}
