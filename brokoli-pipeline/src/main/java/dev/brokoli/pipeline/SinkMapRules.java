package dev.brokoli.pipeline;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.Optional;
import java.util.Set;

final class SinkMapRules {

    private static final Set<String> SINKS = Set.of(IrFields.SINK_FILE, IrFields.SINK_DB, IrFields.SINK_API);

    private SinkMapRules() {
    }

    static void requireGroupedSink(String type, String name, JsonNode config) {
        if (config.path(IrFields.MAP).has(IrFields.GROUP_BY) && !SINKS.contains(type)) {
            throw new PipelineException(type + " " + name + ": only a sink_file, sink_db or sink_api runs once per"
                    + " value of the groupBy columns; any other node runs once per row, and key names its items");
        }
    }

    static void requireWritable(String type, String name, ObjectNode config, List<NodeRef> inputs,
            Optional<NodeMap> map) {
        String node = type + " " + name + ": ";
        if (map.isEmpty()) {
            MapRules.requireNoItemReference(node, config);
            return;
        }
        requireInputIsTheCollection(node, inputs, map.get().collections());
        switch (type) {
            case IrFields.SINK_FILE -> requireAFilePerItem(node, config);
            case IrFields.SINK_DB -> requireAnUpsertPerItem(node, config);
            default -> MapRules.requireItemPositions(node, config);
        }
    }

    private static void requireInputIsTheCollection(String node, List<NodeRef> inputs, List<NodeRef> collections) {
        if (collections.size() > 1) {
            throw new PipelineException(node + "a sink runs once per item of one collection, but its map zips "
                    + collections.size());
        }
        String collection = collections.get(0).nodeId();
        inputs.stream().map(NodeRef::nodeId).filter(input -> !input.equals(collection)).findFirst()
                .ifPresent(input -> {
                    throw new PipelineException(node + "a sink that runs once per item writes the rows of its map's"
                            + " collection " + collection + ", so the rows of its input " + input + " would not be"
                            + " written; give the same node as both");
                });
    }

    private static void requireAFilePerItem(String node, ObjectNode config) {
        String path = config.path(IrFields.PATH).stringValue();
        if (!path.isEmpty() && !MapRules.hasItemReference(path)) {
            throw new PipelineException(node + "the path " + path + " is the same for every item, so each would write"
                    + " over the last; put an item value in it, such as orders_${item.region}.csv");
        }
        ObjectNode others = config.deepCopy();
        others.remove(IrFields.PATH);
        MapRules.firstItemReference(others, "").ifPresent(setting -> {
            throw new PipelineException(node + setting + " has an ${item...} reference, but item values can only be in"
                    + " the path");
        });
    }

    private static void requireAnUpsertPerItem(String node, ObjectNode config) {
        String mode = config.path(IrFields.MODE).stringValue();
        if (!mode.equals(WriteMode.UPSERT.irValue())) {
            throw new PipelineException(node + "a sink_db that runs once per item must be an upsert, because its items"
                    + " commit one by one and a resumed run writes some of them again, but the mode is " + mode
                    + "; give the key columns with upsert(\"id\")");
        }
        for (String setting : List.of(IrFields.CREATE_TABLE, IrFields.TRUNCATE)) {
            if (config.path(setting).asBoolean(false)) {
                throw new PipelineException(node + "a sink_db that runs once per item cannot have " + setting
                        + ", because every item would do it to the same table");
            }
        }
        MapRules.firstItemReference(config, "").ifPresent(setting -> {
            throw new PipelineException(node + setting + " has an ${item...} reference, but a sink_db takes no item"
                    + " values, because a table name cannot come from data");
        });
    }
}
