package dev.brokoli.pipeline;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

final class ConditionalRouting {

    private static final int NEXT_LINE = 0x85;

    private ConditionalRouting() {
    }

    static void requireBranchTarget(String gate, String target, Map<String, String> conditions, List<Edge> edges) {
        if (conditions.containsKey(target)) {
            throw new PipelineException("nested conditional routing is not supported: route the branch of condition "
                    + gate + " to a node that is not a condition, not to condition " + target);
        }
        List<String> fedFrom = edges.stream()
                .filter(edge -> edge.to().equals(target) && !edge.from().equals(gate))
                .map(Edge::from)
                .distinct()
                .sorted()
                .toList();
        if (!fedFrom.isEmpty()) {
            throw new PipelineException("condition branch target " + target + " already has an input from "
                    + String.join(", ", fedFrom) + "; then() returns its target, so a then() chain given to when()"
                    + " or otherwise() routes the branch to the chain's last node and leaves its first node with no"
                    + " input. Route the branch to the first node and chain from it: gate.when(shaped);"
                    + " shaped.then(sink)");
        }
    }

    static void requireValid(Map<String, String> conditions, List<Edge> edges, Set<String> inGroups) {
        Set<String> routed = edges.stream()
                .filter(edge -> edge.condition().isPresent())
                .map(Edge::from)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        for (String gate : routed) {
            long inputs = edges.stream().filter(edge -> edge.to().equals(gate)).count();
            boolean readsTheItem = inputs == 0 && inGroups.contains(gate);
            if (inputs != 1 && !readsTheItem) {
                throw new PipelineException("condition " + gate + " must have exactly one input to route branches,"
                        + " not " + inputs);
            }
            if (blank(conditions.get(gate))) {
                throw new PipelineException("condition " + gate + " has no expression to route its branches by");
            }
            reachable(gate, edges, Edge::to, Edge::from).stream()
                    .filter(conditions::containsKey)
                    .findFirst()
                    .ifPresent(upstream -> {
                        throw nested(gate, upstream);
                    });
            edges.stream()
                    .filter(edge -> edge.from().equals(gate) && edge.condition().isEmpty())
                    .findFirst()
                    .ifPresent(edge -> {
                        throw new PipelineException("condition " + gate + " routes branches, so its edge to "
                                + edge.to() + " must be drawn with when() or otherwise()");
                    });
            reachable(gate, edges, Edge::from, Edge::to).stream()
                    .filter(conditions::containsKey)
                    .findFirst()
                    .ifPresent(downstream -> {
                        throw nested(downstream, gate);
                    });
        }
    }

    static List<String> unroutedProblems(List<String> gates, Map<String, String> conditions, List<Edge> edges,
            String irVersion) {
        String refused = ", and the server refuses that in a pipeline of IR " + irVersion;
        Stream<String> plain = edges.stream()
                .filter(edge -> gates.contains(edge.from()) && edge.condition().isEmpty())
                .map(edge -> "the edge " + edge.from() + EdgeRules.ARROW + edge.to() + " leaves a condition and is no"
                        + " branch" + refused + "; draw it with when() or otherwise()");
        Stream<String> unexpressed = gates.stream()
                .filter(gate -> blank(conditions.get(gate)))
                .map(gate -> "condition " + gate + " has no expression" + refused);
        return Stream.concat(plain, unexpressed).toList();
    }

    private static Set<String> reachable(String start, List<Edge> edges, Function<Edge, String> near,
            Function<Edge, String> far) {
        Set<String> visited = new LinkedHashSet<>();
        Deque<String> pending = new ArrayDeque<>(List.of(start));
        while (!pending.isEmpty()) {
            String node = pending.pop();
            edges.stream()
                    .filter(edge -> near.apply(edge).equals(node))
                    .map(far)
                    .filter(visited::add)
                    .forEach(pending::push);
        }
        return visited;
    }

    private static PipelineException nested(String downstream, String upstream) {
        return new PipelineException("nested conditional routing is not supported: condition " + downstream
                + " is downstream of condition " + upstream);
    }

    private static boolean blank(String expression) {
        return expression.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c)
                || c == NEXT_LINE);
    }
}
