package dev.brokoli.pipeline;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The options of a {@code task} node, which runs a {@code @Task} method. Start from {@link #options()} and change
 * what differs:
 *
 * <pre>{@code
 * TaskNode.options().retries(3).timeout(Duration.ofMinutes(10)).maxMemoryMb(512)
 * TaskNode.options().map(NodeMap.over(customers).key("id"))
 * }</pre>
 *
 * <p>The server stops a task after 30 seconds unless the node has a timeout. If the task runs once per item, the
 * timeout is the time of one item, and a retry runs only the items that did not succeed. A task that says
 * {@code Effects.NON_IDEMPOTENT} is not retried once it has started.
 *
 * @param maxMemoryMb the most memory the task's JVM may use for its heap, in megabytes, if set
 * @param maxCpuTime the most CPU time the task may use, written in seconds, if set
 * @param map the collection the task runs once per item of, if set
 * @param node the options every node has
 */
public record TaskNode(OptionalInt maxMemoryMb, Optional<Duration> maxCpuTime, Optional<NodeMap> map,
        NodeOptions node) implements WithPool<TaskNode> {

    /**
     * Creates the options.
     *
     * @param maxMemoryMb the memory limit in megabytes, if set
     * @param maxCpuTime the CPU time limit, if set
     * @param map the collection the task runs once per item of, if set
     * @param node the options every node has
     * @throws IllegalArgumentException if the memory limit, the CPU time limit or the timeout is not positive, or the
     *         CPU time limit is not a whole number of seconds
     * @throws NullPointerException if a value is {@code null}
     */
    public TaskNode {
        Objects.requireNonNull(maxMemoryMb, "maxMemoryMb");
        Objects.requireNonNull(maxCpuTime, "maxCpuTime");
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(node, "node");
        maxMemoryMb.ifPresent(ResourceLimits::requireMemory);
        maxCpuTime.ifPresent(ResourceLimits::requireCpuTime);
        maxCpuTime.ifPresent(limit -> ResourceLimits.requireNotZero("CPU time limit", limit));
        node.timeout().ifPresent(timeout -> ResourceLimits.requireNotZero("timeout", timeout));
    }

    /**
     * The default options: the server's limits, one run over the whole input, and {@link NodeOptions#defaults()}.
     *
     * @return the default options
     */
    public static TaskNode options() {
        return new TaskNode(OptionalInt.empty(), Optional.empty(), Optional.empty(), NodeOptions.defaults());
    }

    /**
     * These options with a memory limit, which the server gives the task's JVM as the most its heap may use. Without
     * it the server's own limit applies, and if the server has none, the JVM chooses one from the memory of the
     * machine.
     *
     * @param maxMemoryMb the most memory for the heap, in megabytes
     * @return the new options
     * @throws IllegalArgumentException if the limit is not positive
     */
    public TaskNode maxMemoryMb(int maxMemoryMb) {
        return new TaskNode(OptionalInt.of(maxMemoryMb), maxCpuTime, map, node);
    }

    /**
     * These options with a CPU time limit, which only a server on Linux applies.
     *
     * @param maxCpuTime the most CPU time the task may use, a whole number of seconds
     * @return the new options
     * @throws IllegalArgumentException if the limit is not positive or not a whole number of seconds
     */
    public TaskNode maxCpuTime(Duration maxCpuTime) {
        return new TaskNode(maxMemoryMb, Optional.of(Objects.requireNonNull(maxCpuTime, "maxCpuTime")), map, node);
    }

    /**
     * These options with the collection the task runs once per item of, instead of once over its whole input, as
     * {@link NodeMap} says.
     *
     * @param map the collection and how its items run, such as {@code NodeMap.over(customers).key("id")}
     * @return the new options
     */
    public TaskNode map(NodeMap map) {
        return new TaskNode(maxMemoryMb, maxCpuTime, Optional.of(Objects.requireNonNull(map, "map")), node);
    }

    /**
     * These options with other options every node has.
     *
     * @param node the options every node has
     * @return the new options
     * @throws IllegalArgumentException if the timeout is zero, which the server would read as no timeout
     */
    @Override
    public TaskNode node(NodeOptions node) {
        return new TaskNode(maxMemoryMb, maxCpuTime, map, node);
    }
}
