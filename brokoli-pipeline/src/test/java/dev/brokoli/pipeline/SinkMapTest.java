package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SinkMapTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String NOT_MAPPED = ", which only a node that runs once per item can fill; give the node the"
            + " collection its items come from with map(NodeMap.over(collection))";

    private final Pipeline p = Pipeline.builder("Shop").build();
    private final DatasetRef orders = p.sourceDb("Orders", SourceDb.options().query("SELECT 1").connId("shop"));
    private final DatasetRef others = p.sourceDb("Others", SourceDb.options().query("SELECT 2").connId("shop"));
    private final NodeMap perRegion = NodeMap.over(orders).groupBy("region");

    @Test
    void writesTheMapLastAndOneColumnAsTextAndSeveralAsAListAsThePythonSdkDoes() {
        p.sinkFile("Files", SinkFile.options().path("${item.region}.csv").pool("files").retries(1)
                .map(perRegion.maxItems(50).maxParallel(2).onItemFailure(OnItemFailure.CONTINUE)));
        p.sinkDb("Load", SinkDb.options().table("t").upsert("id").pool("db").map(NodeMap.over(orders)));
        p.sinkApi("Push", SinkApi.options().url("https://api.example.com/${item.region}").pool("api")
                .map(NodeMap.over(orders).groupBy("region", "day")));

        assertThat(config(2)).isEqualTo("""
                {"path":"${item.region}.csv","format":"csv","max_retries":1,"retry_backoff":"exponential",\
                "pool":"files","map":{"over":"orders_1","group_by":"region","max_items":50,"max_parallel":2,\
                "on_item_failure":"continue"}}""");
        assertThat(config(3)).isEqualTo("""
                {"table":"t","mode":"upsert","key_columns":["id"],"pool":"db","map":{"over":"orders_1"}}""");
        assertThat(config(4)).isEqualTo("""
                {"url":"https://api.example.com/${item.region}","method":"POST","pool":"api",\
                "map":{"over":"orders_1","group_by":["region","day"]}}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void drawsOneEdgeFromTheCollectionWithOrWithoutAnInput() {
        SinkFile file = SinkFile.options().path("${item.region}.csv").map(perRegion);

        p.sinkFile("Alone", file);
        p.sinkFile("With input", orders, file);
        orders.then(p.sinkFile("Then", file));

        assertThat(JSON.readTree(p.toJson()).path("edges").toString()).isEqualTo("""
                [{"from":"orders_1","to":"alone_1"},{"from":"orders_1","to":"with_input_1"},\
                {"from":"orders_1","to":"then_1"}]""");
    }

    @Test
    void refusesAnInputWhoseRowsTheServerWouldNotWriteAndACollectionThatIsZipped() {
        String before = p.toJson();
        Map<String, Consumer<NodeMap>> sinks = Map.of(
                "sink_file", map -> p.sinkFile("Write", others,
                        SinkFile.options().path("${item.region}.csv").map(map)),
                "sink_db", map -> p.sinkDb("Write", others, SinkDb.options().table("t").upsert("id").map(map)),
                "sink_api", map -> p.sinkApi("Write", others,
                        SinkApi.options().url("https://api.example.com/${item.region}").map(map)));

        sinks.forEach((type, sink) -> {
            assertThatThrownBy(() -> sink.accept(perRegion))
                    .isInstanceOf(PipelineException.class)
                    .hasMessage(type + " Write: a sink that runs once per item writes the rows of its map's collection"
                            + " orders_1, so the rows of its input others_1 would not be written; give the same node"
                            + " as both");
            assertThatThrownBy(() -> sink.accept(NodeMap.zip("order", orders).and("other", others)))
                    .isInstanceOf(PipelineException.class)
                    .hasMessage(type + " Write: a sink runs once per item of one collection, but its map zips 2");
        });
        assertThat(p.toJson()).isEqualTo(before);

        p.sinkFile("Write", orders, SinkFile.options().path("${item.region}.csv").map(NodeMap.zip("one", orders)));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesAFileThatIsTheSameForEveryItemAndAnItemValueOutsideThePath() {
        SinkFile file = SinkFile.options().path("${item.region}.csv").map(perRegion);
        String outside = " has an ${item...} reference, but item values can only be in the path";
        Map<SinkFile, String> refused = new LinkedHashMap<>();
        refused.put(file.path("orders.csv"), "the path orders.csv is the same for every item, so each would write over"
                + " the last; put an item value in it, such as orders_${item.region}.csv");
        refused.put(file.path("orders_${param.region}.csv"), "the path orders_${param.region}.csv is the same for every"
                + " item, so each would write over the last; put an item value in it, such as"
                + " orders_${item.region}.csv");
        refused.put(file.connId("${item.region}"), "conn_id" + outside);
        refused.put(file.format("${item.format}"), "format" + outside);

        assertRefused("sink_file", refused, options -> p.sinkFile("Write", options));

        assertThat(p.sinkFile("Write", file.path("")).nodeId()).isEqualTo("write_1");
    }

    @Test
    void refusesAMappedSinkDbThatAResumedRunWouldWriteTwice() {
        SinkDb upsert = SinkDb.options().table("t").connId("shop").upsert("id").map(perRegion);
        String once = "a sink_db that runs once per item cannot have ";
        String values = " has an ${item...} reference, but a sink_db takes no item values, because a table name cannot"
                + " come from data";
        Map<SinkDb, String> refused = new LinkedHashMap<>();
        for (WriteMode mode : List.of(WriteMode.APPEND, WriteMode.OVERWRITE)) {
            refused.put(upsert.mode(mode), "a sink_db that runs once per item must be an upsert, because its items"
                    + " commit one by one and a resumed run writes some of them again, but the mode is "
                    + mode.irValue() + "; give the key columns with upsert(\"id\")");
        }
        refused.put(upsert.createTable(true), once + "create_table, because every item would do it to the same table");
        refused.put(upsert.truncate(true), once + "truncate, because every item would do it to the same table");
        refused.put(upsert.table("t_${item.region}"), "table" + values);
        refused.put(upsert.upsert("${item.key}"), "key_columns[0]" + values);

        assertRefused("sink_db", refused, options -> p.sinkDb("Write", options));

        p.sinkDb("Write", upsert.createTable(false).truncate(false));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesAnItemReferenceWhereARequestCannotPutAnItemValue() {
        SinkApi push = SinkApi.options().url("https://api.example.com/${item.region}").map(perRegion);
        Map<SinkApi, String> refused = new LinkedHashMap<>();
        refused.put(push.url("/regions/${item.region}"), "url has an ${item...} reference but no scheme and host; write"
                + " the full URL, such as https://api.example.com/customers/${item.id}");
        refused.put(push.url("https://${item.host}/regions"), "an item value in url cannot choose the scheme, host or"
                + " port of the request; it can only be in the path or query");
        refused.put(push.headers(Map.of("X-${item.region}", "1")), "an item value cannot name a header, as in"
                + " headers.X-${item.region}; it can only be a value");
        refused.put(push.body(Map.of("${item.region}", "{{rows}}")), "an item value cannot name a field, as in"
                + " body_template.${item.region}; it can only be a value");
        refused.put(push.basicAuth("${item.user}", "password"), "auth_user has an ${item...} reference, but item values"
                + " can only be in the url's path or query, a headers or params value, or a JSON body");

        assertRefused("sink_api", refused, options -> p.sinkApi("Write", options));

        p.sinkApi("Write", push.headers(Map.of("X-Region", "${item.region}"))
                .body(Map.of("region", "${item.region}", "rows", "{{rows}}")));
        p.sinkApi("Same for every item", push.url("https://api.example.com/orders"));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesAnItemReferenceInASinkThatRunsOnce() {
        String before = p.toJson();

        assertThatThrownBy(() -> p.sinkFile("Write", orders, SinkFile.options().path("${item.region}.csv")))
                .isInstanceOf(PipelineException.class)
                .hasMessage("sink_file Write: path has an ${item...} reference" + NOT_MAPPED);
        assertThatThrownBy(() -> p.sinkDb("Write", orders, SinkDb.options().table("t_${item.region}")))
                .isInstanceOf(PipelineException.class)
                .hasMessage("sink_db Write: table has an ${item...} reference" + NOT_MAPPED);
        assertThatThrownBy(() -> p.sinkApi("Write", orders, SinkApi.options().url("https://api.example.com")
                .headers(Map.of("X-Region", "${item.region}"))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("sink_api Write: headers.X-Region has an ${item...} reference" + NOT_MAPPED);
        assertThat(p.toJson()).isEqualTo(before);
    }

    @Test
    void refusesColumnsToGroupByInEveryNodeThatIsNoSink() {
        String before = p.toJson();
        String onlySinks = ": only a sink_file, sink_db or sink_api runs once per value of the groupBy columns; any"
                + " other node runs once per row, and key names its items";

        Map<String, Runnable> nodes = Map.of(
                "code Score", () -> p.code("Score", Code.python("output_data = rows").map(perRegion)),
                "source_db Read", () -> p.sourceDb("Read", SourceDb.options().query("SELECT 1").map(perRegion)),
                "source_api Fetch", () -> p.sourceApi("Fetch", SourceApi.options().url("https://api.example.com")
                        .map(perRegion)),
                "group Per region", () -> p.group("Per region", Group.options(perRegion),
                        g -> g.code("Score", Code.python("output_data = rows"))));

        nodes.forEach((node, add) -> assertThatThrownBy(add::run)
                .isInstanceOf(PipelineException.class)
                .hasMessage(node + onlySinks));
        assertThat(p.toJson()).isEqualTo(before);
    }

    @Test
    void refusesANullMap() {
        assertThatThrownBy(() -> SinkFile.options().map(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("map");
        assertThatThrownBy(() -> SinkDb.options().map(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("map");
        assertThatThrownBy(() -> SinkApi.options().map(null)).isInstanceOf(NullPointerException.class)
                .hasMessage("map");
    }

    private <T> void assertRefused(String type, Map<T, String> refused, Consumer<T> sink) {
        String before = p.toJson();
        refused.forEach((options, message) -> assertThatThrownBy(() -> sink.accept(options))
                .isInstanceOf(PipelineException.class)
                .hasMessage(type + " Write: " + message));
        assertThat(p.toJson()).isEqualTo(before);
    }

    private String config(int node) {
        JsonNode nodes = JSON.readTree(p.toJson()).path("nodes");
        return nodes.get(node).path("config").toString();
    }
}
