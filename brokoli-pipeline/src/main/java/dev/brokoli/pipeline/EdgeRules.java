package dev.brokoli.pipeline;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

final class EdgeRules {

    private static final Set<String> NO_OUTGOING_EDGES = Set.of(IrFields.SINK_FILE, IrFields.SINK_DB,
            IrFields.SINK_API, IrFields.NOTIFY, IrFields.MIGRATE);
    static final String ARROW = " -> ";

    private EdgeRules() {
    }

    static void requireAllowed(String from, String fromType, String to, String toType, Set<String> mappedOver) {
        if (NO_OUTGOING_EDGES.contains(fromType)) {
            throw new PipelineException("the server refuses the edge " + from + ARROW + to + ": node " + from
                    + " (type " + fromType + ") cannot have outgoing edges");
        }
        if (Capabilities.isSource(toType) && !mappedOver.contains(from)) {
            throw new PipelineException("the server refuses the edge " + from + ARROW + to + ": node " + to
                    + " (type " + toType + ") cannot receive incoming edges");
        }
    }

    static void requireOneInput(String from, String to, String toType, List<Edge> edges) {
        if (!toType.equals(IrFields.APPLY_PIPELINES)) {
            return;
        }
        edges.stream().filter(edge -> edge.to().equals(to) && !edge.from().equals(from)).findFirst()
                .ifPresent(edge -> {
                    throw new PipelineException("the server refuses the edge " + from + ARROW + to + ": node " + to
                            + " (type " + toType + ") has exactly one input, and " + edge.from() + " is it");
                });
    }

    static void requireAcyclic(String from, String to, List<Edge> edges) {
        Map<String, String> reachedFrom = new HashMap<>();
        Deque<String> pending = new ArrayDeque<>(List.of(to));
        reachedFrom.put(to, to);
        while (!pending.isEmpty() && !reachedFrom.containsKey(from)) {
            String node = pending.removeFirst();
            for (Edge edge : edges) {
                if (edge.from().equals(node) && reachedFrom.putIfAbsent(edge.to(), node) == null) {
                    pending.addLast(edge.to());
                }
            }
        }
        if (reachedFrom.containsKey(from)) {
            throw new PipelineException("the server refuses the edge " + from + ARROW + to + ": it closes the cycle "
                    + String.join(ARROW, cycle(from, to, reachedFrom)));
        }
    }

    private static List<String> cycle(String from, String to, Map<String, String> reachedFrom) {
        List<String> path = new ArrayList<>(List.of(from));
        for (String node = from; !node.equals(to); node = reachedFrom.get(node)) {
            path.add(reachedFrom.get(node));
        }
        Collections.reverse(path);
        path.add(0, from);
        return path;
    }
}
