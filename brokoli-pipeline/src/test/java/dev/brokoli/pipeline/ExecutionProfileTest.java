package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ExecutionProfileTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final SourceApi ITEMS = SourceApi.options().url("/items");
    private static final Pagination PAGES = Pagination.offset(100);

    @Test
    void writesEveryValueAndTheProfilesNameInThePythonSdksOrder() {
        JsonNode config = config(ITEMS.pagination(PAGES).sourceType("rest").records("data")
                .profile(ExecutionProfile.publicApiSafe()));

        assertThat(config.toString()).isEqualTo("""
                {"url":"/items","method":"GET","response":"dataset","records":"data","timeout":30,"max_retries":3,\
                "retry_backoff":"exponential","retry_delay":1000,\
                "execution":{"profile":{"name":"public_api_safe","version":1,"strict":false},"max_concurrency":2,\
                "requests_per_second":2.0,"retry_scope":"page","checkpoint_every":10,"page_max_retries":3,\
                "page_retry_backoff":"exponential"},"source_type":"rest",\
                "pagination":{"strategy":"offset","page_size":100,"offset_param":"offset","limit_param":"limit"},\
                "_schema_hint":"api_response"}""");
    }

    @Test
    void letsTheNodesOwnRetriesAndTimeoutWinWhicheverIsSetFirst() {
        SourceApi own = ITEMS.retries(5, Backoff.LINEAR).retryDelay(Duration.ofMillis(250))
                .timeout(Duration.ofSeconds(90));

        JsonNode config = config(own.profile(ExecutionProfile.publicApiSafe()));

        assertThat(config.path("max_retries").intValue()).isEqualTo(5);
        assertThat(config.path("retry_backoff").stringValue()).isEqualTo("linear");
        assertThat(config.path("retry_delay").intValue()).isEqualTo(250);
        assertThat(config.path("timeout").intValue()).isEqualTo(90);
        assertThat(config(ITEMS.profile(ExecutionProfile.publicApiSafe()).retries(5, Backoff.LINEAR)
                .retryDelay(Duration.ofMillis(250)).timeout(Duration.ofSeconds(90)))).isEqualTo(config);
    }

    @Test
    void letsThePaginationsOwnExecutionWinAndKeepsTheRestOfTheProfile() {
        JsonNode execution = config(ITEMS.profile(ExecutionProfile.strict())
                .pagination(PAGES.execution(PageExecution.options().maxConcurrency(4)))).path("execution");

        assertThat(execution.path("max_concurrency").intValue()).isEqualTo(4);
        assertThat(execution.path("profile").path("name").stringValue()).isEqualTo("strict");
        assertThat(execution.path("checkpoint_every").intValue()).isEqualTo(10);
    }

    static Stream<Pagination> paginationsThatRunOneRequestAtATime() {
        return Stream.of(Pagination.cursor("next", "after"), Pagination.nextLink("next"), Pagination.linkHeader());
    }

    @ParameterizedTest
    @MethodSource("paginationsThatRunOneRequestAtATime")
    void writesAStrictProfileWithAPaginationThatRunsOneRequestAtATime(Pagination pagination) {
        JsonNode config = config(ITEMS.pagination(pagination).profile(ExecutionProfile.strict()));

        assertThat(config.path("pagination").path("strategy").stringValue())
                .isEqualTo(pagination.strategy().irValue());
        assertThat(config.path("execution").path("max_concurrency").intValue()).isEqualTo(1);
    }

    @ParameterizedTest
    @MethodSource("paginationsThatRunOneRequestAtATime")
    void refusesAStrictProfileThatRunsSeveralRequestsWhereThePaginationRunsOne(Pagination pagination) {
        Pipeline p = Pipeline.builder("Items").build();
        ExecutionProfile strict = ExecutionProfile.strict();
        String refusal = "source_api Fetch: the strict profile cannot run 4 requests at once with a "
                + pagination.strategy().irValue() + " pagination, because each request needs the response before it;"
                + " use a max concurrency of 1, Pagination.offset or Pagination.numbered, or another profile";

        assertThatThrownBy(() -> p.sourceApi("Fetch", ITEMS.pagination(pagination).profile(strict.maxConcurrency(4))))
                .isInstanceOf(PipelineException.class).hasMessage(refusal);
        assertThatThrownBy(() -> p.sourceApi("Fetch", ITEMS.profile(strict)
                .pagination(pagination.execution(PageExecution.options().maxConcurrency(4)))))
                .isInstanceOf(PipelineException.class).hasMessage(refusal);

        p.sourceApi("One", ITEMS.profile(strict.maxConcurrency(4))
                .pagination(pagination.execution(PageExecution.options().maxConcurrency(1))));
        p.sourceApi("Offset", ITEMS.profile(strict.maxConcurrency(4)).pagination(PAGES));
        p.sourceApi("Numbered", ITEMS.profile(strict.maxConcurrency(4)).pagination(Pagination.numbered("page")));
        p.sourceApi("Safe", ITEMS.pagination(pagination).profile(ExecutionProfile.publicApiSafe()));
        p.sourceApi("Fast", ITEMS.pagination(pagination).profile(ExecutionProfile.highThroughput(20)));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesAStrictProfileWithNoPagination() {
        Pipeline p = Pipeline.builder("Items").build();

        assertThatThrownBy(() -> p.sourceApi("Fetch", ITEMS.profile(ExecutionProfile.strict())))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_api Fetch: the strict profile needs a pagination, because its checkpoint has no"
                        + " effect without one; add a pagination, or use another profile");

        p.sourceApi("Safe", ITEMS.profile(ExecutionProfile.publicApiSafe()));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesAProfileOnANodeThatRunsOncePerItem() {
        Pipeline p = Pipeline.builder("Items").build();
        DatasetRef customers = p.sourceFile("Customers", SourceFile.options().path("/in.csv"));
        SourceApi mapped = ITEMS.map(NodeMap.over(customers).maxParallel(1));

        assertThatThrownBy(() -> p.sourceApi("Fetch", mapped.profile(ExecutionProfile.highThroughput(20))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_api Fetch: a node that runs once per item cannot have the high_throughput"
                        + " profile: a profile checkpoints, a checkpoint belongs to the node, and every item would"
                        + " overwrite it");
    }

    @Test
    void refusesAValueThatIsNotPositiveAndAnExecutionWithAValueLeftOut() {
        assertThatThrownBy(() -> ExecutionProfile.highThroughput(0)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExecutionProfile.strict().requestsPerSecond(-1))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExecutionProfile.strict().maxConcurrency(0))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> ExecutionProfile.strict().checkpointEvery(0))
                .isInstanceOf(IllegalArgumentException.class);

        PageExecution complete = ExecutionProfile.strict().execution();
        assertThat(new ExecutionProfile(ProfileKind.STRICT, complete)).isEqualTo(ExecutionProfile.strict());
        assertThatThrownBy(() -> new ExecutionProfile(ProfileKind.STRICT, PageExecution.options()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("the strict profile does not set every value of its execution");
    }

    @Test
    void keepsTheProfileWhenTheOtherOptionsAreSetAfterIt() {
        ExecutionProfile profile = ExecutionProfile.publicApiSafe();
        DatasetRef customers = Pipeline.builder("Items").build()
                .sourceFile("Customers", SourceFile.options().path("/in.csv"));

        assertThat(SourceApi.options().profile(profile).url("/items").method("POST")
                .headers(Map.of("Accept", "application/json")).params(Map.of("a", "1"))
                .body(List.of()).connId("api").records("data").sourceType("rest")
                .schema(DatasetSchema.of(Column.of("id", DataType.int64()))).pagination(PAGES)
                .map(NodeMap.over(customers)).retries(1).profile()).contains(profile);
    }

    private static JsonNode config(SourceApi options) {
        Pipeline p = Pipeline.builder("Items").build();
        p.sourceApi("Fetch", options);
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
        return JSON.readTree(p.toJson()).path("nodes").get(0).path("config");
    }
}
