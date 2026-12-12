package dev.brokoli.pipeline;

import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.Objects;
import java.util.Optional;

record Edge(String from, String to, Optional<Boolean> condition) {

    Edge {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        Objects.requireNonNull(condition, "condition");
    }

    static Edge plain(String from, String to) {
        return new Edge(from, to, Optional.empty());
    }

    boolean joins(Edge other) {
        return from.equals(other.from) && to.equals(other.to);
    }

    ObjectNode toJson() {
        ObjectNode edge = JsonNodeFactory.instance.objectNode();
        edge.put(IrFields.FROM, from);
        edge.put(IrFields.TO, to);
        condition.ifPresent(selected -> edge.put(IrFields.CONDITION, selected));
        return edge;
    }
}
