package dev.brokoli.pipeline;

import dev.brokoli.bundle.TaskBundle;
import tools.jackson.databind.JsonNode;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

final class PortRules {

    private static final List<String> ONE_INPUT = List.of(IrFields.INPUT);
    private static final List<String> ONE_RESULT = List.of(IrFields.RESULT);

    private PortRules() {
    }

    static List<String> inputs(JsonNode nodeInterface) {
        return nodeInterface == null ? ONE_INPUT : List.copyOf(nodeInterface.path(IrFields.INPUTS).propertyNames());
    }

    static List<String> outputs(JsonNode nodeInterface) {
        return nodeInterface == null ? ONE_RESULT : List.copyOf(nodeInterface.path(IrFields.OUTPUTS).propertyNames());
    }

    static void requireOnePortWhenRunPerItem(TaskBundle bundle, boolean mapped, Optional<String> group) {
        if (!mapped && group.isEmpty()) {
            return;
        }
        List<String> inputs = inputs(bundle.nodeInterface());
        List<String> outputs = outputs(bundle.nodeInterface());
        String runs = "task " + bundle.name() + (mapped ? " runs once per item" : " is in group " + group.get());
        if (!ONE_RESULT.containsAll(outputs)) {
            throw new PipelineException(runs + ", where a task has one result, but it has the outputs "
                    + String.join(", ", outputs) + "; name them in a task after it");
        }
        if (!ONE_INPUT.containsAll(inputs)) {
            throw new PipelineException(runs + ", where a task has one input, but it has the inputs "
                    + String.join(", ", inputs));
        }
    }

    static List<Input> bind(TaskBundle bundle, List<NodeRef> inOrder, TaskNode options) {
        List<String> names = inputs(bundle.nodeInterface());
        boolean mapped = options.map().isPresent();
        String task = "task " + bundle.name();
        if (!mapped && inOrder.size() > names.size()) {
            throw new PipelineException(task + " takes " + names.size() + (names.size() == 1 ? " input" : " inputs")
                    + ", and " + inOrder.size() + " were given; a union before it makes one input of several nodes");
        }
        List<Input> inputs = new ArrayList<>();
        Set<String> given = new HashSet<>();
        for (int i = 0; i < inOrder.size(); i++) {
            String name = mapped ? IrFields.INPUT : names.get(i);
            given.add(name);
            inputs.add(Input.of(inOrder.get(i), name));
        }
        for (TaskNode.NamedInput input : options.inputs()) {
            if (!names.contains(input.name())) {
                throw new PipelineException(task + " has no input " + input.name() + ", it has " + listed(names));
            }
            if (!given.add(input.name()) && !mapped) {
                throw new PipelineException(task + " was given the input " + input.name() + " twice");
            }
            inputs.add(Input.of(input.node(), input.name()));
        }
        requireEachRequiredInput(task, bundle.nodeInterface(), given);
        return inputs;
    }

    static List<String> withoutANode(JsonNode nodeInterface, Collection<String> given) {
        return inputs(nodeInterface).stream()
                .filter(name -> !name.equals(IrFields.INPUT) && !given.contains(name))
                .toList();
    }

    static void requirePorts(Edge edge, JsonNode fromInterface, JsonNode toInterface, boolean toIsMapped,
            List<Edge> edges) {
        List<String> outputs = outputs(fromInterface);
        if (!outputs.contains(edge.fromPort().orElse(IrFields.RESULT))) {
            throw new PipelineException("the edge " + edge + " does not say which output of " + edge.from()
                    + " it is from, and the node has " + String.join(", ", outputs) + "; name one, such as output(\""
                    + outputs.get(0) + "\")");
        }
        if (toIsMapped && edge.fromPort().isPresent()) {
            throw new PipelineException("the server refuses the edge " + edge + ": node " + edge.to() + " runs once per"
                    + " item, and an edge into such a node cannot name an output; add a node between them, such as a"
                    + " transform, that reads output " + edge.fromPort().get());
        }
        if (toInterface != null) {
            requireInput(edge, inputs(toInterface), toIsMapped, edges);
        }
    }

    private static void requireInput(Edge edge, List<String> inputs, boolean toIsMapped, List<Edge> edges) {
        String port = edge.toPort().orElse(IrFields.INPUT);
        if (!inputs.contains(port)) {
            throw new PipelineException("the edge " + edge + " does not say which input of " + edge.to()
                    + " it goes into, and the node has " + listed(inputs) + "; give the inputs to task(...) when you"
                    + " add the node");
        }
        edges.stream()
                .filter(other -> !toIsMapped && other.to().equals(edge.to()) && other.toPort().equals(edge.toPort()))
                .findFirst()
                .ifPresent(other -> {
                    throw new PipelineException("the edge " + edge + " is one too many: the input " + port
                            + " of a task takes one node, and " + other.from() + " goes into it; a union before the"
                            + " task makes one input of several nodes");
                });
    }

    private static void requireEachRequiredInput(String task, JsonNode nodeInterface, Set<String> given) {
        List<String> missing = withoutANode(nodeInterface, given).stream()
                .filter(name -> !nodeInterface.path(IrFields.INPUTS).path(name).path(IrFields.CARDINALITY).asString("")
                        .equals(IrFields.OPTIONAL))
                .toList();
        if (!missing.isEmpty()) {
            throw new PipelineException(task + " has no node for " + listed(missing) + "; give it one in the order of"
                    + " the parameters or with TaskNode.options().input(\"" + missing.get(0) + "\", node), or make the"
                    + " parameter @Nullable");
        }
    }

    private static String listed(List<String> inputs) {
        return inputs.isEmpty() ? "no input"
                : (inputs.size() == 1 ? "the input " : "the inputs ") + String.join(", ", inputs);
    }

    record Input(NodeRef node, Optional<String> port) {

        static Input of(NodeRef node) {
            return new Input(node, Optional.empty());
        }

        static Input of(NodeRef node, String port) {
            return new Input(node, Optional.of(port).filter(name -> !name.equals(IrFields.INPUT)));
        }

        Edge edgeTo(String id) {
            return Edge.plain(node, id).into(port);
        }
    }
}
