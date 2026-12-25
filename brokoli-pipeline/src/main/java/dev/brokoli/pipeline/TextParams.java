package dev.brokoli.pipeline;

import tools.jackson.databind.JsonNode;

import java.util.HashMap;
import java.util.Map;

final class TextParams {

    private TextParams() {
    }

    static Map<String, String> of(Map<String, ?> params) {
        Map<String, String> texts = new HashMap<>();
        params.forEach((name, value) ->
                texts.put(name, text(JsonValues.of(IrFields.PARAMS + "." + name, value))));
        return Map.copyOf(texts);
    }

    private static String text(JsonNode value) {
        return value.isString() ? value.stringValue() : PythonJson.dumpsSpaced(value);
    }
}
