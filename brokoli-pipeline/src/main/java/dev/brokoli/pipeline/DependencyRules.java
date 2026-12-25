package dev.brokoli.pipeline;

import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Stream;

final class DependencyRules {

    private DependencyRules() {
    }

    static void requireOnePerPipeline(String name, String pipelineId, List<String> ids, List<Dependency> rules) {
        Set<String> seen = new HashSet<>();
        Stream.concat(ids.stream(), rules.stream().map(Dependency::pipelineId)).forEach(id -> {
            if (id.equals(pipelineId)) {
                throw new PipelineException("pipeline " + name + " depends on itself, which the server refuses");
            }
            if (!seen.add(id)) {
                throw new PipelineException("pipeline " + name + " depends on " + id + " more than once, and the"
                        + " server uses only one of them and drops the others without an error; keep one");
            }
        });
    }

    static ObjectNode json(Dependency dependency) {
        ObjectNode rule = JsonNodeFactory.instance.objectNode();
        rule.put(IrFields.PIPELINE_ID, dependency.pipelineId());
        rule.put(IrFields.STATE, dependency.state().irValue());
        rule.put(IrFields.MODE, dependency.mode().irValue());
        dependency.within().ifPresent(limit -> rule.put(IrFields.WITHIN_SECONDS, limit.toSeconds()));
        if (dependency.whenPaused()) {
            rule.put(IrFields.WHEN_PAUSED, true);
        }
        return rule;
    }
}
