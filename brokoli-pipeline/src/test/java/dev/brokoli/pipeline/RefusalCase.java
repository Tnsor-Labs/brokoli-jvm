package dev.brokoli.pipeline;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.cfg.JsonNodeFeature;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.util.List;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;

record RefusalCase(String name, String core, Supplier<Pipeline> accepted, Consumer<ObjectNode> change,
        Supplier<Pipeline> refused) {

    static final String VALIDATE = "ValidatePipeline";
    static final String SAVE = "Pipeline.Validate";
    static final String WRITE = "RefuseUnearnedWrite";
    static final String WAIT = "parseWaitCondition";
    static final String PAGINATE = "FetchPaginatedResumable";
    static final String FETCH = "runSourceAPI";
    static final String BIND = "bindSQLParams";
    static final String STATEMENTS = "GenerateSQL";
    static final String PARTS = "uploadPartSize";

    static final JsonMapper JSON = JsonMapper.builder()
            .enable(JsonNodeFeature.WRITE_PROPERTIES_SORTED)
            .build();
    private static final String ANY_DIGEST = "sha256:" + "0".repeat(64);

    static RefusalCase changed(String name, Supplier<Pipeline> accepted, Consumer<ObjectNode> change,
            Supplier<Pipeline> refused) {
        return new RefusalCase(name, VALIDATE, accepted, change, refused);
    }

    static RefusalCase text(String name, String core, String good, String bad, Function<String, Pipeline> pipeline) {
        return new RefusalCase(name, core, () -> pipeline.apply(good), ir -> replaceText(ir, good, bad),
                () -> pipeline.apply(bad));
    }

    static RefusalCase text(String name, String good, String bad, Function<String, Pipeline> pipeline) {
        return text(name, VALIDATE, good, bad, pipeline);
    }

    static RefusalCase edge(String name, Supplier<Pipeline> accepted, String from, String to,
            Supplier<Pipeline> refused) {
        return changed(name, accepted, ir -> ir.withArray("edges").addObject().put("from", from).put("to", to),
                refused);
    }

    static ObjectNode node(JsonNode ir, String id) {
        return (ObjectNode) ir.path("nodes").valueStream()
                .filter(node -> node.path("id").stringValue().equals(id))
                .findFirst().orElseThrow(() -> new AssertionError("no node " + id + " in " + ir));
    }

    static ObjectNode config(JsonNode ir, String id) {
        return (ObjectNode) node(ir, id).path("config");
    }

    ObjectNode acceptedIr() {
        ObjectNode ir = (ObjectNode) JSON.readTree(accepted.get().toJson());
        ir.path("nodes").valueStream()
                .map(node -> node.path("config").path("task_bundle"))
                .filter(JsonNode::isObject)
                .forEach(bundle -> ((ObjectNode) bundle).put("digest", ANY_DIGEST));
        return ir;
    }

    ObjectNode refusedIr() {
        ObjectNode ir = acceptedIr();
        change.accept(ir);
        return ir;
    }

    String json() {
        return """
                {"name":%s,"core":%s,"accepted":%s,"refused":%s}""".formatted(JSON.writeValueAsString(name),
                JSON.writeValueAsString(core), JSON.writeValueAsString(acceptedIr()),
                JSON.writeValueAsString(refusedIr()));
    }

    List<String> problems() {
        try {
            return refused.get().validate();
        } catch (PipelineException | IllegalArgumentException refusal) {
            return List.of(refusal.getMessage());
        }
    }

    private static void replaceText(ObjectNode ir, String good, String bad) {
        String changed = ir.toString().replace(JSON.writeValueAsString(good), JSON.writeValueAsString(bad));
        ir.removeAll();
        ir.setAll((ObjectNode) JSON.readTree(changed));
    }
}
