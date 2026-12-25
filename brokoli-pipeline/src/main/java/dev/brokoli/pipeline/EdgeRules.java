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
    private static final Map<String, Integer> EXACT_INPUTS = Map.of(IrFields.JOIN, 2, IrFields.CONTRACT_GATE, 1,
            IrFields.CONDITION, 1, IrFields.APPLY_PIPELINES, 1);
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

    static void requireInputLeft(String from, String to, String toType, List<Edge> edges) {
        List<String> inputs = edges.stream().filter(edge -> edge.to().equals(to)).map(Edge::from).toList();
        int exact = EXACT_INPUTS.getOrDefault(toType, Integer.MAX_VALUE);
        if (inputs.size() >= exact && !inputs.contains(from)) {
            throw new PipelineException("the edge " + from + ARROW + to + " is one too many: node " + to + " (type "
                    + toType + ") takes exactly " + exact + (exact == 1 ? " input" : " inputs")
                    + ", and it already has " + String.join(" and ", inputs));
        }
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
