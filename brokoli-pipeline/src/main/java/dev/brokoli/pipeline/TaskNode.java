package dev.brokoli.pipeline;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * The options of a {@code task} node, which runs a {@code @Task} method. Start from {@link #options()} and change
 * what differs:
 *
 * <pre>{@code
 * TaskNode.options().retries(3).timeout(Duration.ofMinutes(10)).maxMemoryMb(512)
 * TaskNode.options().map(NodeMap.over(customers).key("id"))
 * TaskNode.options().input("paid", parts.output("orders")).input("returned", parts.output("refunds"))
 * }</pre>
 *
 * <p>The server stops a task after 30 seconds unless the node has a timeout. If the task runs once per item, the
 * timeout is the time of one item, and a retry runs only the items that did not succeed. A task that says
 * {@code Effects.NON_IDEMPOTENT} is not retried once it has started.
 *
 * @param maxMemoryMb the most memory the task's JVM may use for its heap, in megabytes, if set
 * @param maxCpuTime the most CPU time the task may use, written in seconds, if set
 * @param map the collection the task runs once per item of, if set
 * @param inputs the nodes that go into the task's inputs by name, in the order given
 * @param node the options every node has
 */
public record TaskNode(OptionalInt maxMemoryMb, Optional<Duration> maxCpuTime, Optional<NodeMap> map,
        List<NamedInput> inputs, NodeOptions node) implements WithPool<TaskNode> {

    /**
     * Creates the options, with a copy of the inputs.
     *
     * @param maxMemoryMb the memory limit in megabytes, if set
     * @param maxCpuTime the CPU time limit, if set
     * @param map the collection the task runs once per item of, if set
     * @param inputs the nodes that go into the task's inputs by name
     * @param node the options every node has
     * @throws IllegalArgumentException if the memory limit, the CPU time limit or the timeout is not positive, the CPU
     *         time limit is not a whole number of seconds, or two inputs have the same name
     * @throws NullPointerException if a value is {@code null}
     */
    public TaskNode {
        Objects.requireNonNull(maxMemoryMb, "maxMemoryMb");
        Objects.requireNonNull(maxCpuTime, "maxCpuTime");
        Objects.requireNonNull(map, "map");
        inputs = List.copyOf(inputs);
        Objects.requireNonNull(node, "node");
        maxMemoryMb.ifPresent(ResourceLimits::requireMemory);
        maxCpuTime.ifPresent(ResourceLimits::requireCpuTime);
        maxCpuTime.ifPresent(limit -> ResourceLimits.requireNotZero("CPU time limit", limit));
        node.timeout().ifPresent(timeout -> ResourceLimits.requireNotZero("timeout", timeout));
        Set<String> names = new HashSet<>();
        for (NamedInput input : inputs) {
            if (!names.add(input.name())) {
                throw new IllegalArgumentException("the inputs have the name " + input.name() + " twice");
            }
        }
    }

    /**
     * The default options: the server's limits, one run over the whole input, and {@link NodeOptions#defaults()}.
     *
     * @return the default options
     */
    public static TaskNode options() {
        return new TaskNode(OptionalInt.empty(), Optional.empty(), Optional.empty(), List.of(),
                NodeOptions.defaults());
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
        return new TaskNode(OptionalInt.of(maxMemoryMb), maxCpuTime, map, inputs, node);
    }

    /**
     * These options with a CPU time limit, which only a server on Linux applies.
     *
     * @param maxCpuTime the most CPU time the task may use, a whole number of seconds
     * @return the new options
     * @throws IllegalArgumentException if the limit is not positive or not a whole number of seconds
     */
    public TaskNode maxCpuTime(Duration maxCpuTime) {
        return new TaskNode(maxMemoryMb, Optional.of(Objects.requireNonNull(maxCpuTime, "maxCpuTime")), map, inputs,
                node);
    }

    /**
     * These options with the collection the task runs once per item of, instead of once over its whole input, as
     * {@link NodeMap} says.
     *
     * @param map the collection and how its items run, such as {@code NodeMap.over(customers).key("id")}
     * @return the new options
     */
    public TaskNode map(NodeMap map) {
        return new TaskNode(maxMemoryMb, maxCpuTime, Optional.of(Objects.requireNonNull(map, "map")), inputs, node);
    }

    /**
     * These options with a node that goes into one of the task's inputs by its name, after the ones they have. The
     * inputs of a task with several have the names of its parameters, and the one of a task with one input is
     * {@code "input"}. An input can also be given to {@code task(...)} in the order of the parameters, but not both
     * ways.
     *
     * @param name the name of the parameter, such as {@code "returned"}
     * @param node the node, or one output of it, such as {@code parts.output("refunds")}
     * @return the new options
     * @throws IllegalArgumentException if the options have an input of that name, or the name is empty
     */
    public TaskNode input(String name, NodeRef node) {
        List<NamedInput> more = new ArrayList<>(inputs);
        more.add(new NamedInput(name, node));
        return new TaskNode(maxMemoryMb, maxCpuTime, map, more, this.node);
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
        return new TaskNode(maxMemoryMb, maxCpuTime, map, inputs, node);
    }

    /**
     * A node that goes into one of a task's inputs.
     *
     * @param name the name of the input, such as {@code "returned"}
     * @param node the node, or one output of it
     */
    public record NamedInput(String name, NodeRef node) {

        /**
         * Creates the input.
         *
         * @param name the name
         * @param node the node
         * @throws IllegalArgumentException if the name is empty
         * @throws NullPointerException if a value is {@code null}
         */
        public NamedInput {
            Objects.requireNonNull(name, "name");
            Objects.requireNonNull(node, "node");
            if (name.isEmpty()) {
                throw new IllegalArgumentException("the name of an input is empty");
            }
        }
    }
}
