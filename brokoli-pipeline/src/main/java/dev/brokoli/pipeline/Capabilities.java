package dev.brokoli.pipeline;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static java.util.Map.entry;

final class Capabilities {

    private static final String SOURCE = "source";
    private static final String SINK = "sink";
    private static final String COMPUTE = "compute";
    private static final String DATASET_OUTPUT = "dataset-output";

    private static final List<String> DATASET_SOURCE = List.of(SOURCE, DATASET_OUTPUT);
    private static final List<String> DATASET_COMPUTE = List.of(COMPUTE, DATASET_OUTPUT);
    private static final List<String> SINK_ONLY = List.of(SINK);
    private static final List<String> COMPUTE_ONLY = List.of(COMPUTE);

    private static final Map<String, List<String>> BY_NODE_TYPE = Map.ofEntries(
            entry(IrFields.SOURCE_FILE, DATASET_SOURCE),
            entry(IrFields.SOURCE_API, DATASET_SOURCE),
            entry(IrFields.SOURCE_DB, DATASET_SOURCE),
            entry(IrFields.DBT, DATASET_SOURCE),
            entry(IrFields.MIGRATE, DATASET_SOURCE),
            entry(IrFields.CALL, DATASET_SOURCE),
            entry(IrFields.SINK_DB, SINK_ONLY),
            entry(IrFields.SINK_FILE, SINK_ONLY),
            entry(IrFields.SINK_API, SINK_ONLY),
            entry(IrFields.UNION, DATASET_COMPUTE),
            entry("dataset_map", DATASET_COMPUTE),
            entry("dataset_filter", DATASET_COMPUTE),
            entry("project", DATASET_COMPUTE),
            entry("aggregate", DATASET_COMPUTE),
            entry("filter", DATASET_COMPUTE),
            entry(IrFields.BASH, COMPUTE_ONLY),
            entry(IrFields.CONTRACT_GATE, COMPUTE_ONLY),
            entry(IrFields.CODE, COMPUTE_ONLY),
            entry(IrFields.CONDITION, COMPUTE_ONLY),
            entry(IrFields.JOIN, COMPUTE_ONLY),
            entry(IrFields.NOTIFY, COMPUTE_ONLY),
            entry(IrFields.QUALITY_CHECK, COMPUTE_ONLY),
            entry("sql_generate", COMPUTE_ONLY),
            entry(IrFields.TASK, COMPUTE_ONLY),
            entry(IrFields.TRANSFORM, COMPUTE_ONLY),
            entry(IrFields.WAIT, DATASET_COMPUTE),
            entry(IrFields.GROUP, DATASET_COMPUTE),
            entry(IrFields.APPLY_PIPELINES, DATASET_COMPUTE));

    private static final Set<String> RUNS_WITHOUT_INPUT = Set.of(IrFields.CODE, IrFields.BASH, IrFields.WAIT,
            IrFields.CALL);

    private Capabilities() {
    }

    static List<String> of(String nodeType) {
        return BY_NODE_TYPE.getOrDefault(nodeType, COMPUTE_ONLY);
    }

    static List<String> of(PluginKind kind) {
        return switch (kind) {
            case SOURCE -> DATASET_SOURCE;
            case SINK -> SINK_ONLY;
            case TRANSFORM, ACTION -> DATASET_COMPUTE;
        };
    }

    static boolean isBrokolis(String nodeType) {
        return BY_NODE_TYPE.containsKey(nodeType);
    }

    static boolean isSource(String nodeType, List<String> capabilities) {
        return capabilities.contains(SOURCE) && !runsWithoutInput(nodeType);
    }

    static boolean runsWithoutInput(String nodeType) {
        return RUNS_WITHOUT_INPUT.contains(nodeType);
    }
}
