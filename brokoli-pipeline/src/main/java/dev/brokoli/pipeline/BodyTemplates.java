package dev.brokoli.pipeline;

import tools.jackson.databind.JsonNode;

final class BodyTemplates {

    private static final String ROWS = "{{rows}}";

    private BodyTemplates() {
    }

    static JsonNode of(String node, Object body) {
        String path = node + ": " + IrFields.BODY;
        JsonNode template = JsonValues.of(path, body);
        if (!holdsRows(template)) {
            throw new PipelineException(path + " has no value \"" + ROWS + "\" for the rows of each batch, and the"
                    + " server refuses a body that would send none of them");
        }
        return template;
    }

    private static boolean holdsRows(JsonNode template) {
        if (template.isString()) {
            return template.stringValue().equals(ROWS);
        }
        return template.values().stream().anyMatch(BodyTemplates::holdsRows);
    }
}
