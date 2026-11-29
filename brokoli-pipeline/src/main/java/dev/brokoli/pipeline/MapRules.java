package dev.brokoli.pipeline;

import dev.brokoli.bundle.TaskBundle;
import dev.brokoli.bundle.internal.Utf8;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

final class MapRules {

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final String QUERY_ITEM_REFERENCE = "${item.";
    private static final Pattern ITEM_REFERENCE = Pattern.compile("\\$\\{item\\.[^}]*\\}");
    private static final String MAP_IT = ", which only a node that runs once per item can fill; give the node the"
            + " collection its items come from with map(NodeMap.over(collection))";
    private static final int ONE_AT_A_TIME = 1;

    private MapRules() {
    }

    static List<NodeRef> withCollections(List<NodeRef> inputs, ObjectNode config, Optional<NodeMap> map) {
        map.ifPresent(found -> config.set(IrFields.MAP, json(found)));
        List<NodeRef> collections = map.map(NodeMap::collections).orElse(List.of());
        return Stream.concat(inputs.stream(), collections.stream()).toList();
    }

    static Set<String> over(JsonNode config) {
        JsonNode over = config.path(IrFields.MAP).path(IrFields.OVER);
        if (over.isString()) {
            return Set.of(over.stringValue());
        }
        Set<String> ids = new HashSet<>();
        over.values().forEach(id -> ids.add(id.stringValue()));
        return ids;
    }

    static void requireQueryMapped(String name, String query, Optional<NodeMap> map) {
        if (map.isEmpty() && query.contains(QUERY_ITEM_REFERENCE)) {
            throw new PipelineException(IrFields.SOURCE_DB + " " + name + ": the query has an ${item...} reference"
                    + MAP_IT);
        }
    }

    static void requireRequestMapped(String name, JsonNode config, Optional<NodeMap> map) {
        if (map.isEmpty()) {
            firstItemReference(config, "").ifPresent(path -> {
                throw new PipelineException(IrFields.SOURCE_API + " " + name + ": " + path + " has an ${item...}"
                        + " reference" + MAP_IT);
            });
        }
    }

    static void requireMappableExecution(String name, Optional<NodeMap> map, Optional<Pagination> pagination) {
        Optional<PageExecution> execution = pagination.flatMap(Pagination::execution);
        if (map.isEmpty() || execution.isEmpty()) {
            return;
        }
        execution.get().checkpointEvery().ifPresent(pages -> {
            throw new PipelineException(IrFields.SOURCE_API + " " + name + ": a node that runs once per item cannot"
                    + " checkpoint every " + pages + " pages: a checkpoint belongs to the node, and every item would"
                    + " overwrite it");
        });
        int parallel = map.get().maxParallel().orElse(ONE_AT_A_TIME);
        execution.get().requestsPerSecond().ifPresent(rate -> {
            if (parallel > ONE_AT_A_TIME) {
                throw new PipelineException(IrFields.SOURCE_API + " " + name + ": " + rate + " requests per second"
                        + " paces one item's requests, so with " + parallel + " items at once the API would see up"
                        + " to " + parallel + " times that rate; set the map's max parallel to 1, and the rate"
                        + " holds across items");
            }
        });
    }

    static void requireMappableTask(TaskBundle bundle, Optional<NodeMap> map) {
        if (map.isEmpty()) {
            return;
        }
        JsonNode nodeInterface = bundle.nodeInterface().orElseGet(JSON::objectNode);
        String task = IrFields.TASK + " " + bundle.name() + ": " + bundle.className() + "." + bundle.method();
        if (nodeInterface.path(IrFields.INPUTS).path(IrFields.INPUT).path(IrFields.VALUE).path(IrFields.KIND)
                .asString("").isEmpty()) {
            throw new PipelineException(task + " declares no input port, but a task that runs once per item"
                    + " receives each item as its input");
        }
        for (Map.Entry<String, JsonNode> port : nodeInterface.path(IrFields.OUTPUTS).properties()) {
            if (storesBytes(port.getValue().path(IrFields.VALUE))) {
                throw new PipelineException(task + " outputs an artifact on the port " + port.getKey() + ", but a"
                        + " task that runs once per item can only output datasets");
            }
        }
    }

    private static boolean storesBytes(JsonNode value) {
        return switch (value.path(IrFields.KIND).asString("")) {
            case IrFields.ARTIFACT -> true;
            case IrFields.COLLECTION -> storesBytes(value.path(IrFields.ITEMS));
            default -> false;
        };
    }

    private static Optional<String> firstItemReference(JsonNode value, String path) {
        if (value.isString()) {
            return ITEM_REFERENCE.matcher(value.stringValue()).find() ? Optional.of(path) : Optional.empty();
        }
        if (value.isObject()) {
            List<Map.Entry<String, JsonNode>> properties = new ArrayList<>(value.properties());
            properties.sort(Map.Entry.comparingByKey(Utf8.ORDER));
            for (Map.Entry<String, JsonNode> property : properties) {
                String child = path.isEmpty() ? property.getKey() : path + "." + property.getKey();
                if (ITEM_REFERENCE.matcher(property.getKey()).find()) {
                    return Optional.of(child);
                }
                Optional<String> found = firstItemReference(property.getValue(), child);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        if (value.isArray()) {
            for (int i = 0; i < value.size(); i++) {
                Optional<String> found = firstItemReference(value.get(i), path + "[" + i + "]");
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        return Optional.empty();
    }

    private static ObjectNode json(NodeMap map) {
        ObjectNode json = JSON.objectNode();
        map.collection().ifPresent(collection -> json.put(IrFields.OVER, collection.nodeId()));
        if (!map.zipped().isEmpty()) {
            ObjectNode over = json.putObject(IrFields.OVER);
            map.zipped().forEach(zipped -> over.put(zipped.name(), zipped.collection().nodeId()));
        }
        map.key().ifPresent(key -> json.put(IrFields.KEY, key));
        map.maxItems().ifPresent(count -> json.put(IrFields.MAX_ITEMS, count));
        map.maxParallel().ifPresent(count -> json.put(IrFields.MAX_PARALLEL, count));
        map.onItemFailure().ifPresent(policy -> json.put(IrFields.ON_ITEM_FAILURE, policy.irValue()));
        return json;
    }
}
