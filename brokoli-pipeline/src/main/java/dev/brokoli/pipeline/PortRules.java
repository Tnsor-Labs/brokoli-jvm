package dev.brokoli.pipeline;

import dev.brokoli.bundle.TaskBundle;
import tools.jackson.databind.JsonNode;

import java.util.Set;
import java.util.TreeSet;

final class PortRules {

    private static final Set<String> ONE_INPUT = Set.of(IrFields.INPUT);
    private static final Set<String> ONE_RESULT = Set.of(IrFields.RESULT);

    private PortRules() {
    }

    static void requireOneInputAndOneResult(TaskBundle bundle) {
        JsonNode nodeInterface = bundle.nodeInterface();
        Set<String> inputs = names(nodeInterface.path(IrFields.INPUTS));
        Set<String> outputs = names(nodeInterface.path(IrFields.OUTPUTS));
        if (!ONE_INPUT.containsAll(inputs) || !ONE_RESULT.containsAll(outputs)) {
            throw new PipelineException("task " + bundle.name() + " has the inputs " + String.join(", ", inputs)
                    + " and the outputs " + String.join(", ", outputs) + ", and the pipeline builder cannot connect"
                    + " named inputs and outputs yet");
        }
    }

    private static Set<String> names(JsonNode ports) {
        return new TreeSet<>(ports.propertyNames());
    }
}
