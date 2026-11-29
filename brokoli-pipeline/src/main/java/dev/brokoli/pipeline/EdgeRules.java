package dev.brokoli.pipeline;

import java.util.Set;

final class EdgeRules {

    private static final Set<String> NO_OUTGOING_EDGES = Set.of(IrFields.SINK_FILE, IrFields.SINK_DB,
            IrFields.SINK_API, IrFields.NOTIFY, IrFields.MIGRATE);

    private EdgeRules() {
    }

    static void requireAllowed(String from, String fromType, String to, String toType) {
        if (NO_OUTGOING_EDGES.contains(fromType)) {
            throw new PipelineException("the server refuses the edge " + from + " -> " + to + ": node " + from
                    + " (type " + fromType + ") cannot have outgoing edges");
        }
        if (Capabilities.isSource(toType)) {
            throw new PipelineException("the server refuses the edge " + from + " -> " + to + ": node " + to
                    + " (type " + toType + ") cannot receive incoming edges");
        }
    }
}
