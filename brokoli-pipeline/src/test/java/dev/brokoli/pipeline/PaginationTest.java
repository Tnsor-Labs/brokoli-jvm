package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.Optional;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PaginationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesEachStrategyWithItsFieldsAndDefaultsInThePythonSdksOrder() {
        assertThat(config(Pagination.offset(100)).path("pagination").toString()).isEqualTo("""
                {"strategy":"offset","page_size":100,"offset_param":"offset","limit_param":"limit"}""");
        assertThat(config(Pagination.offset(300).endFlag("endOfRecords").limitParam("take").offsetParam("skip")
                .maxRecords(30_000)).path("pagination").toString()).isEqualTo("""
                {"strategy":"offset","page_size":300,"max_records":30000,"offset_param":"skip","limit_param":"take",\
                "end_flag":"endOfRecords"}""");
        assertThat(config(Pagination.cursor("meta.next_cursor", "cursor")).path("pagination").toString())
                .isEqualTo("""
                        {"strategy":"cursor","cursor_path":"meta.next_cursor","cursor_param":"cursor"}""");
        assertThat(config(Pagination.numbered("page")).path("pagination").toString()).isEqualTo("""
                {"strategy":"numbered","page_param":"page","start":1}""");
        assertThat(config(Pagination.numbered("p").totalPagesPath("meta.total_pages").start(0)).path("pagination")
                .toString()).isEqualTo("""
                {"strategy":"numbered","page_param":"p","start":0,"total_pages_path":"meta.total_pages"}""");
        assertThat(config(Pagination.nextLink("paging.next")).path("pagination").toString()).isEqualTo("""
                {"strategy":"next_link","next_path":"paging.next"}""");
        assertThat(config(Pagination.linkHeader()).path("pagination").toString()).isEqualTo("""
                {"strategy":"link_header","rel":"next"}""");
        assertThat(config(Pagination.linkHeader().rel("next-page")).path("pagination").toString()).isEqualTo("""
                {"strategy":"link_header","rel":"next-page"}""");
    }

    @Test
    void writesTheExecutionBesideThePaginationInThePythonSdksOrder() {
        JsonNode config = config(Pagination.offset(100).execution(PageExecution.options()
                .pageRetryBackoff(Backoff.LINEAR)
                .pageMaxRetries(0)
                .checkpointEvery(10)
                .retryScope(RetryScope.PAGE)
                .requestsPerSecond(2.5)
                .maxConcurrency(4)));

        assertThat(config.path("execution").toString()).isEqualTo("""
                {"max_concurrency":4,"requests_per_second":2.5,"retry_scope":"page","checkpoint_every":10,\
                "page_max_retries":0,"page_retry_backoff":"linear"}""");
    }

    @Test
    void writesNoExecutionForOptionsThatSetNothingAsThePythonSdkDoes() {
        assertThat(config(Pagination.offset(100).execution(PageExecution.options())).has("execution")).isFalse();
        assertThat(config(Pagination.offset(100)).has("execution")).isFalse();
    }

    @Test
    void rendersAWholeNumberOfRequestsPerSecondAsAnInteger() {
        Pipeline p = Pipeline.builder("Items").build();
        p.sourceApi("Fetch", SourceApi.options().url("/items")
                .pagination(Pagination.offset(100).execution(PageExecution.options().requestsPerSecond(5))));

        assertThat(p.render()).contains("""
                "requests_per_second": 5
                """);
    }

    @Test
    void refusesAPageSizeOrMostRecordsThatIsNotPositive() {
        assertThatThrownBy(() -> Pagination.offset(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the page size 0 is not positive");
        assertThatThrownBy(() -> Pagination.offset(100).maxRecords(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the max records -1 is not positive");
        assertThat(Pagination.offset(1).maxRecords(1).maxRecords()).hasValue(1);
        assertThat(Pagination.numbered("page").start(-1).start()).hasValue(-1);
    }

    @Test
    void refusesAStrategyWithoutWhatTheServerNeedsForIt() {
        assertThatThrownBy(() -> Pagination.cursor("", "cursor"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a cursor pagination needs a cursor path");
        assertThatThrownBy(() -> Pagination.cursor("meta.next", ""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a cursor pagination needs a cursor param");
        assertThatThrownBy(() -> Pagination.numbered(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a numbered pagination needs a page param");
        assertThatThrownBy(() -> Pagination.nextLink(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a next_link pagination needs a next path");
        assertThatThrownBy(() -> Pagination.linkHeader().rel(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a link_header pagination needs a rel");
        assertThatThrownBy(() -> Pagination.offset(100).offsetParam(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("an offset pagination needs an offset param");
        assertThatThrownBy(() -> Pagination.offset(100).limitParam(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("an offset pagination needs a limit param");
        assertThatThrownBy(() -> new Pagination(PaginationStrategy.OFFSET, OptionalInt.empty(), OptionalInt.empty(),
                Optional.of("offset"), Optional.of("limit"), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), OptionalInt.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("an offset pagination needs a page size");
        assertThatThrownBy(() -> new Pagination(PaginationStrategy.NUMBERED, OptionalInt.empty(), OptionalInt.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.of("page"), OptionalInt.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a numbered pagination needs a start");
    }

    @Test
    void refusesAnEmptyOptionalPath() {
        assertThatThrownBy(() -> Pagination.offset(100).endFlag(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the end flag of an offset pagination is empty");
        assertThatThrownBy(() -> Pagination.numbered("page").totalPagesPath(""))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the total pages path of a numbered pagination is empty");
    }

    @Test
    void refusesAFieldOfAnotherStrategy() {
        assertThatThrownBy(() -> Pagination.cursor("meta.next", "cursor").maxRecords(500))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the max records 500 is only read by an offset pagination, but the strategy is cursor");
        assertThatThrownBy(() -> Pagination.numbered("page").endFlag("done"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the end flag done is only read by an offset pagination, but the strategy is numbered");
        assertThatThrownBy(() -> Pagination.nextLink("paging.next").offsetParam("skip"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the offset param skip is only read by an offset pagination, but the strategy is"
                        + " next_link");
        assertThatThrownBy(() -> Pagination.linkHeader().start(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the start 0 is only read by a numbered pagination, but the strategy is link_header");
        assertThatThrownBy(() -> Pagination.offset(100).totalPagesPath("meta.total"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the total pages path meta.total is only read by a numbered pagination, but the strategy"
                        + " is offset");
        assertThatThrownBy(() -> Pagination.offset(100).rel("prev"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the rel prev is only read by a link_header pagination, but the strategy is offset");
        assertThatThrownBy(() -> new Pagination(PaginationStrategy.NEXT_LINK, OptionalInt.of(10), OptionalInt.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.of("next"), Optional.empty(),
                Optional.empty(), OptionalInt.empty(), Optional.empty(), Optional.of("paging.next"),
                Optional.empty(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the page size 10 is only read by an offset pagination, but the strategy is next_link");
    }

    @Test
    void refusesExecutionValuesTheServerCannotUse() {
        assertThatThrownBy(() -> PageExecution.options().maxConcurrency(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the max concurrency 0 is not positive");
        assertThatThrownBy(() -> PageExecution.options().checkpointEvery(0))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the checkpoint every 0 is not positive");
        assertThatThrownBy(() -> PageExecution.options().pageMaxRetries(-1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the page max retries -1 is negative");
        for (double rate : new double[] {0, -1, Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThatThrownBy(() -> PageExecution.options().requestsPerSecond(rate))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the requests per second " + rate + " is not a positive finite number");
        }
        PageExecution accepted = PageExecution.options().maxConcurrency(1).checkpointEvery(1).pageMaxRetries(0)
                .requestsPerSecond(Double.MIN_VALUE);
        assertThat(accepted.pageMaxRetries()).hasValue(0);
        assertThat(accepted.requestsPerSecond()).hasValue(Double.MIN_VALUE);
    }

    @Test
    void refusesANullValue() {
        assertThatThrownBy(() -> Pagination.cursor(null, "cursor"))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("cursorPath");
        assertThatThrownBy(() -> Pagination.offset(100).execution(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("execution");
        assertThatThrownBy(() -> PageExecution.options().retryScope(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("retryScope");
        assertThatThrownBy(() -> SourceApi.options().pagination(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("pagination");
    }

    private static JsonNode config(Pagination pagination) {
        Pipeline p = Pipeline.builder("Items").build();
        p.sourceApi("Fetch", SourceApi.options().url("https://api.example.com/items").pagination(pagination));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
        return JSON.readTree(p.toJson()).path("nodes").get(0).path("config");
    }
}
