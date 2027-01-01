package dev.brokoli.pipeline;

import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.Objects;
import java.util.Optional;

record Edge(String from, String to, Optional<Boolean> condition, Optional<String> fromPort,
        Optional<String> toPort) {

    Edge {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(condition, "condition");
        Objects.requireNonNull(fromPort, "fromPort");
        Objects.requireNonNull(toPort, "toPort");
    }

    static Edge plain(NodeRef from, String to) {
        return new Edge(from.nodeId(), to, Optional.empty(), from.port(), Optional.empty());
    }

    static Edge branch(NodeRef gate, String to, boolean selected) {
        return new Edge(gate.nodeId(), to, Optional.of(selected), gate.port(), Optional.empty());
    }

    Edge into(Optional<String> port) {
        return new Edge(from, to, condition, fromPort, port);
    }

    boolean joinsTheNodesOf(Edge other) {
        return from.equals(other.from) && to.equals(other.to);
    }

    boolean joinsThePortsOf(Edge other) {
        return joinsTheNodesOf(other) && fromPort.equals(other.fromPort) && toPort.equals(other.toPort);
    }

    @Override
    public String toString() {
        return from + EdgeRules.ARROW + to;
    }

    ObjectNode toJson() {
        ObjectNode edge = JsonNodeFactory.instance.objectNode();
        edge.put(IrFields.FROM, from);
        edge.put(IrFields.TO, to);
        condition.ifPresent(selected -> edge.put(IrFields.CONDITION, selected));
        fromPort.ifPresent(port -> edge.put(IrFields.FROM_PORT, port));
        toPort.ifPresent(port -> edge.put(IrFields.TO_PORT, port));
        return edge;
    }
}
