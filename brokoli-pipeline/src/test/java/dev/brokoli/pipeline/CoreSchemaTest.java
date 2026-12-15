package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ObjectNode;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

class CoreSchemaTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final Path CORE_CONTRACT = Path.of(System.getProperty("brokoli.core-contract", "../core-contract"));
    private static final Path DATASET_SCHEMA_CASES = CORE_CONTRACT.resolve("docs/schema/fixtures/dataset-schema-v1");
    private static final Path CORE_GROUP_GOLDEN = CORE_CONTRACT.resolve("docs/schema/fixtures/sdk-emitted-2.3-group.json");
    private static final Path PYTHON_GROUP_GOLDEN = Path.of(
            System.getProperty("brokoli.python-reference", "../python-reference"))
            .resolve("expected/group.ir.json");
    private static final String VIOLATION = "_violation";
    private static final String FIRST_NODE_INSIDE_THE_GROUP = "/nodes/1/nodes/0";
    private static final String ID = "id";

    @Test
    void acceptsTheMappedGroupGoldensOfCoreAndOfThePythonSdk() throws IOException {
        for (Path golden : List.of(CORE_GROUP_GOLDEN, PYTHON_GROUP_GOLDEN)) {
            assertThat(CoreSchema.pipelineErrors(Files.readString(golden))).as(golden.toString()).isEmpty();
        }
    }

    @Test
    void refusesAGroupWhoseInnerNodeHasNoId() throws IOException {
        ObjectNode golden = (ObjectNode) JSON.readTree(Files.readString(CORE_GROUP_GOLDEN));
        ObjectNode inner = (ObjectNode) golden.at(FIRST_NODE_INSIDE_THE_GROUP);
        assertThat(inner.has(ID)).isTrue();
        inner.remove(ID);

        assertThat(CoreSchema.pipelineErrors(JSON.writeValueAsString(golden))).isNotEmpty();
    }

    @Test
    void acceptsEveryPositiveDatasetSchemaCaseOfCore() throws IOException {
        List<Path> cases = cases("positive");

        assertThat(cases).isNotEmpty();
        for (Path positive : cases) {
            assertThat(CoreSchema.datasetSchemaErrors(Files.readString(positive))).as(positive.toString()).isEmpty();
        }
    }

    @Test
    void refusesEveryNegativeDatasetSchemaCaseOfCoreWithoutItsViolationNote() throws IOException {
        List<Path> cases = cases("negative");

        assertThat(cases).isNotEmpty();
        for (Path negative : cases) {
            ObjectNode document = (ObjectNode) JSON.readTree(Files.readString(negative));
            assertThat(document.has(VIOLATION)).as(negative.toString()).isTrue();
            document.remove(VIOLATION);
            assertThat(CoreSchema.datasetSchemaErrors(JSON.writeValueAsString(document))).as(negative.toString()).isNotEmpty();
        }
    }

    private static List<Path> cases(String kind) throws IOException {
        try (Stream<Path> files = Files.list(DATASET_SCHEMA_CASES.resolve(kind))) {
            return files.filter(file -> file.toString().endsWith(".json")).sorted().toList();
        }
    }
}
