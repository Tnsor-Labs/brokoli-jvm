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
    private static final String SCHEME_SEPARATOR = "://";
    private static final String AUTHORITY_ENDS = "/?#";
    private static final char FRAGMENT = '#';

    private MapRules() {
    }

    static List<NodeRef> withCollections(List<NodeRef> inputs, ObjectNode config, Optional<NodeMap> map) {
        write(config, map);
        return Stream.concat(inputs.stream(), collections(map).stream()).toList();
    }

    static List<NodeRef> collections(Optional<NodeMap> map) {
        return map.map(NodeMap::collections).orElse(List.of());
    }

    static void write(ObjectNode config, Optional<NodeMap> map) {
        map.ifPresent(found -> config.set(IrFields.MAP, json(found)));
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
        String node = IrFields.SOURCE_API + " " + name + ": ";
        if (map.isEmpty()) {
            requireNoItemReference(node, config);
        } else {
            requireItemPositions(node, config);
        }
    }

    static void requireArtifactRunsOnce(String name, JsonNode config) {
        firstItemReference(config, "").ifPresent(path -> {
            throw new PipelineException(IrFields.SOURCE_API + " " + name + ": " + path + " has an ${item...}"
                    + " reference, which only a node that runs once per item can fill, and one with an artifact"
                    + " response cannot: the server cannot combine the files of the items");
        });
    }

    static void requireNoItemReference(String node, JsonNode config) {
        firstItemReference(config, "").ifPresent(path -> {
            throw new PipelineException(node + path + " has an ${item...} reference" + MAP_IT);
        });
    }

    static void requireItemPositions(String node, JsonNode config) {
        for (Map.Entry<String, JsonNode> property : sorted(config)) {
            itemPositionError(property.getKey(), property.getValue()).ifPresent(error -> {
                throw new PipelineException(node + error);
            });
        }
    }

    private static Optional<String> itemPositionError(String key, JsonNode value) {
        return switch (key) {
            case IrFields.MAP -> Optional.empty();
            case IrFields.URL -> urlItemPositionError(value.asString(""));
            case IrFields.HEADERS, IrFields.PARAMS -> nameItemPositionError(key, value);
            case IrFields.BODY, IrFields.BODY_TEMPLATE -> bodyItemPositionError(key, value);
            default -> firstItemReference(value, key).map(path -> path + " has an ${item...} reference, but item"
                    + " values can only be in the url's path or query, a headers or params value, or a JSON body");
        };
    }

    private static Optional<String> urlItemPositionError(String url) {
        if (!hasItemReference(url)) {
            return Optional.empty();
        }
        int scheme = url.indexOf(SCHEME_SEPARATOR);
        if (scheme < 0) {
            return Optional.of("url has an ${item...} reference but no scheme and host; write the full URL, such as"
                    + " https://api.example.com/customers/${item.id}");
        }
        int authorityEnd = url.length();
        for (int i = scheme + SCHEME_SEPARATOR.length(); i < url.length(); i++) {
            if (AUTHORITY_ENDS.indexOf(url.charAt(i)) >= 0) {
                authorityEnd = i;
                break;
            }
        }
        if (hasItemReference(url.substring(0, authorityEnd))) {
            return Optional.of("an item value in url cannot choose the scheme, host or port of the request; it can"
                    + " only be in the path or query");
        }
        int fragment = url.indexOf(FRAGMENT, authorityEnd);
        if (fragment >= 0 && hasItemReference(url.substring(fragment))) {
            return Optional.of("an item value in url cannot be in the fragment, which is never sent");
        }
        return Optional.empty();
    }

    private static Optional<String> nameItemPositionError(String key, JsonNode values) {
        String kind = key.equals(IrFields.HEADERS) ? "header" : "param";
        return sorted(values).stream().map(Map.Entry::getKey).filter(MapRules::hasItemReference).findFirst()
                .map(name -> "an item value cannot name a " + kind + ", as in " + key + "." + name + "; it can only"
                        + " be a value");
    }

    private static Optional<String> bodyItemPositionError(String key, JsonNode body) {
        if (body.isString() && hasItemReference(body.stringValue())) {
            return Optional.of("the body is text, and an item value cannot be put safely in text whose format the"
                    + " server does not know; give the body as a JSON object or array");
        }
        return fieldNameItemReference(body, key).map(path -> "an item value cannot name a field, as in "
                + path + "; it can only be a value");
    }

    private static Optional<String> fieldNameItemReference(JsonNode value, String path) {
        if (value.isObject()) {
            for (Map.Entry<String, JsonNode> property : sorted(value)) {
                String child = path + "." + property.getKey();
                if (hasItemReference(property.getKey())) {
                    return Optional.of(child);
                }
                Optional<String> found = fieldNameItemReference(property.getValue(), child);
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        if (value.isArray()) {
            for (int i = 0; i < value.size(); i++) {
                Optional<String> found = fieldNameItemReference(value.get(i), path + "[" + i + "]");
                if (found.isPresent()) {
                    return found;
                }
            }
        }
        return Optional.empty();
    }

    private static List<Map.Entry<String, JsonNode>> sorted(JsonNode object) {
        List<Map.Entry<String, JsonNode>> properties = new ArrayList<>(object.properties());
        properties.sort(Map.Entry.comparingByKey(Utf8.ORDER));
        return properties;
    }

    static boolean hasItemReference(String text) {
        return ITEM_REFERENCE.matcher(text).find();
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
        JsonNode nodeInterface = bundle.nodeInterface();
        String task = IrFields.TASK + " " + bundle.name() + ": " + bundle.className() + "." + bundle.method();
        if (nodeInterface.path(IrFields.INPUTS).path(IrFields.INPUT).path(IrFields.VALUE).path(IrFields.KIND)
                .asString("").isEmpty()) {
            throw new PipelineException(task + " declares no input port, but a task that runs once per item"
                    + " receives each item as its input");
        }
    }

    static Optional<String> firstItemReference(JsonNode value, String path) {
        if (value.isString()) {
            return hasItemReference(value.stringValue()) ? Optional.of(path) : Optional.empty();
        }
        if (value.isObject()) {
            for (Map.Entry<String, JsonNode> property : sorted(value)) {
                String child = path.isEmpty() ? property.getKey() : path + "." + property.getKey();
                if (hasItemReference(property.getKey())) {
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
        if (map.groupBy().size() == 1) {
            json.put(IrFields.GROUP_BY, map.groupBy().get(0));
        } else if (!map.groupBy().isEmpty()) {
            map.groupBy().forEach(json.putArray(IrFields.GROUP_BY)::add);
        }
        map.maxItems().ifPresent(count -> json.put(IrFields.MAX_ITEMS, count));
        map.maxParallel().ifPresent(count -> json.put(IrFields.MAX_PARALLEL, count));
        map.onItemFailure().ifPresent(policy -> json.put(IrFields.ON_ITEM_FAILURE, policy.irValue()));
        return json;
    }
}
