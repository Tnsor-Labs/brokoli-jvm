package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class NodeMapTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String NOT_MAPPED = ", which only a node that runs once per item can fill; give the node the"
            + " collection its items come from with map(NodeMap.over(collection))";

    @Test
    void writesTheMapBlockAsThePythonSdkWritesIt() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef customers = customers(p);
        DatasetRef regions = regions(p);

        p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM orders WHERE customer_id = ${item.id}")
                .connId("shop").map(NodeMap.over(customers).key("id").maxItems(500).maxParallel(8)
                        .onItemFailure(OnItemFailure.FAIL)));
        p.code("One", Code.python("output_data = rows").map(NodeMap.zip("customer", customers)));
        p.code("Two", Code.python("output_data = rows").map(NodeMap.zip("region", regions).and("customer", customers)
                .onItemFailure(OnItemFailure.CONTINUE)));

        JsonNode nodes = JSON.readTree(p.toJson()).path("nodes");
        assertThat(nodes.get(2).path("config")).isEqualTo(JSON.readTree("""
                {"query":"SELECT * FROM orders WHERE customer_id = ${item.id}","conn_id":"shop",\
                "_schema_hint":"query_result","map":{"over":"customers_1","key":"id","max_items":500,\
                "max_parallel":8,"on_item_failure":"fail"}}"""));
        assertThat(nodes.get(3).path("config").path("map")).isEqualTo(JSON.readTree("""
                {"over":{"customer":"customers_1"}}"""));
        assertThat(nodes.get(4).path("config").path("map").toString()).isEqualTo("""
                {"over":{"region":"regions_1","customer":"customers_1"},"on_item_failure":"continue"}""");
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void drawsAnEdgeFromEachCollectionAfterTheInputsInTheOrderTheyAreGiven() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef customers = customers(p);
        DatasetRef regions = regions(p);
        DatasetRef zones = p.sourceDb("Zones", SourceDb.options().query("SELECT zone FROM zones").connId("shop"));

        p.code("Pair", customers, Code.python("output_data = rows").map(NodeMap.zip("zone", zones)
                .and("customer", customers).and("region", regions)));

        assertThat(JSON.readTree(p.toJson()).path("edges")).isEqualTo(JSON.readTree("""
                [{"from":"customers_1","to":"pair_1"},{"from":"zones_1","to":"pair_1"},\
                {"from":"regions_1","to":"pair_1"}]"""));
    }

    @Test
    void letsOnlyTheCollectionOfAMappedSourceDrawAnEdgeIntoIt() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef customers = customers(p);
        DatasetRef regions = regions(p);
        DatasetRef orders = p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM orders").connId("shop")
                .map(NodeMap.over(customers)));
        DatasetRef profile = p.sourceApi("Profile", SourceApi.options().url("https://api.example.com/p/${item.id}")
                .map(NodeMap.zip("customer", customers)));

        customers.then(orders);
        customers.then(profile);
        String before = p.toJson();

        assertThatThrownBy(() -> regions.then(orders))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge regions_1 -> orders_1: node orders_1 (type source_db) cannot"
                        + " receive incoming edges");
        assertThatThrownBy(() -> regions.then(profile))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge regions_1 -> profile_1: node profile_1 (type source_api)"
                        + " cannot receive incoming edges");
        ConditionRef gate = customers.then(p.conditionNode("Gate", Condition.options().expression("rows > 0")));
        assertThatThrownBy(() -> gate.when(p.sourceDb("Late", SourceDb.options().query("SELECT 1").connId("shop")
                .map(NodeMap.over(customers)))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge gate_1 -> late_1: node late_1 (type source_db) cannot receive"
                        + " incoming edges");
        DatasetRef perGate = p.sourceDb("Per gate", SourceDb.options().query("SELECT 1").connId("shop")
                .map(NodeMap.over(gate)));
        assertThatThrownBy(() -> gate.when(perGate))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the edge gate_1 -> per_gate_1 cannot belong to more than one branch");
        assertThat(JSON.readTree(p.toJson()).path("edges")).isEqualTo(JSON.readTree("""
                [{"from":"customers_1","to":"orders_1"},{"from":"customers_1","to":"profile_1"},\
                {"from":"customers_1","to":"gate_1"},{"from":"customers_1","to":"late_1"},\
                {"from":"gate_1","to":"per_gate_1"}]"""));
        assertThat(JSON.readTree(before).path("edges")).isEqualTo(JSON.readTree("""
                [{"from":"customers_1","to":"orders_1"},{"from":"customers_1","to":"profile_1"}]"""));
        assertThat(CoreSchema.pipelineErrors(before)).isEmpty();
    }

    @Test
    void refusesACollectionTheServerRefusesAnEdgeFromAndLeavesThePipelineAsItWas() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef customers = customers(p);
        NodeRef written = customers.then(p.sinkFile("Write", SinkFile.options().path("/out/customers.csv")));
        String before = p.toJson();

        assertThatThrownBy(() -> p.sourceDb("Orders", SourceDb.options().query("SELECT 1").connId("shop")
                .map(NodeMap.over(written))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("the server refuses the edge write_1 -> orders_1: node write_1 (type sink_file) cannot"
                        + " have outgoing edges");
        assertThat(p.toJson()).isEqualTo(before);
        assertThat(p.sourceDb("Orders", SourceDb.options().query("SELECT 1").connId("shop")).nodeId())
                .isEqualTo("orders_1");

        Pipeline other = Pipeline.builder("Other").build();
        assertThatThrownBy(() -> other.code("Score", Code.python("output_data = rows").map(NodeMap.over(customers))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("nodes from different pipelines cannot be connected: customers_1 is not a node of"
                        + " pipeline Other");
    }

    @Test
    void refusesAnItemReferenceInANodeThatRunsOnce() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef customers = customers(p);

        assertThatThrownBy(() -> p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM o WHERE id = ${item.id")
                .connId("shop")))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_db Orders: the query has an ${item...} reference" + NOT_MAPPED);
        assertThatThrownBy(() -> p.sourceApi("Profile", SourceApi.options().url("https://api.example.com/${item.id}")))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_api Profile: url has an ${item...} reference" + NOT_MAPPED);
        assertThatThrownBy(() -> p.sourceApi("Profile", SourceApi.options().url("https://api.example.com/p")
                .headers(Map.of("X-Customer", "${item.id}", "Accept", "${item.type}"))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_api Profile: headers.Accept has an ${item...} reference" + NOT_MAPPED);
        assertThatThrownBy(() -> p.sourceApi("Profile", SourceApi.options().url("https://api.example.com/p")
                .params(Map.of("${item.name}", "1"))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_api Profile: params.${item.name} has an ${item...} reference" + NOT_MAPPED);
        assertThatThrownBy(() -> p.sourceApi("Profile", SourceApi.options().url("https://api.example.com/p")
                .body(Map.of("filters", List.of("active", "${item.id}")))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_api Profile: body.filters[1] has an ${item...} reference" + NOT_MAPPED);
        assertThatThrownBy(() -> p.sourceApi("Profile", SourceApi.options().url("https://api.example.com/${item.id}")
                .headers(Map.of("Accept", "${item.type}"))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_api Profile: headers.Accept has an ${item...} reference" + NOT_MAPPED);

        assertThat(p.sourceApi("Partial", SourceApi.options().url("https://api.example.com/${item.id")).nodeId())
                .isEqualTo("partial_1");
        p.sourceDb("Orders", SourceDb.options().query("SELECT * FROM o WHERE id = ${item.id}").connId("shop")
                .map(NodeMap.over(customers)));
        p.sourceApi("Profile", SourceApi.options().url("https://api.example.com/${item.id}")
                .body(Map.of("filters", List.of("${item.id}"))).map(NodeMap.over(customers)));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesAnItemReferenceWhereTheServerCannotPutAnItemValue() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef customers = customers(p);
        SourceApi profile = SourceApi.options().url("https://api.example.com/customers/${item.id}")
                .map(NodeMap.over(customers));
        String scheme = "url has an ${item...} reference but no scheme and host; write the full URL, such as"
                + " https://api.example.com/customers/${item.id}";
        String authority = "an item value in url cannot choose the scheme, host or port of the request; it can only"
                + " be in the path or query";
        String fragment = "an item value in url cannot be in the fragment, which is never sent";
        String places = " has an ${item...} reference, but item values can only be in the url's path or query, a"
                + " headers or params value, or a JSON body";
        Map<SourceApi, String> refused = new LinkedHashMap<>();
        refused.put(profile.url("/customers/${item.id}").connId("api"), scheme);
        refused.put(profile.url(Interpolation.env("API_URL") + "/customers/${item.id}"), scheme);
        refused.put(profile.url("https://${item.host}/customers"), authority);
        refused.put(profile.url("https://user:${item.password}@api.example.com/customers"), authority);
        refused.put(profile.url("https://api.example.com:${item.port}/customers"), authority);
        refused.put(profile.url("https://api.example.com/customers#${item.id}"), fragment);
        refused.put(profile.url("https://api.example.com/customers?a=1#part-${item.id}"), fragment);
        refused.put(profile.headers(Map.of("X-${item.id}", "1")), "an item value cannot name a header, as in"
                + " headers.X-${item.id}; it can only be a value");
        refused.put(profile.params(Map.of("${item.name}", "1")), "an item value cannot name a param, as in"
                + " params.${item.name}; it can only be a value");
        refused.put(profile.body("id=${item.id}"), "the body is text, and an item value cannot be put safely in text"
                + " whose format the server does not know; give the body as a JSON object or array");
        refused.put(profile.body(Map.of("filters", Map.of("${item.field}", 1))), "an item value cannot name a field,"
                + " as in body.filters.${item.field}; it can only be a value");
        refused.put(profile.body(List.of(Map.of("${item.field}", 1))), "an item value cannot name a field, as in"
                + " body[0].${item.field}; it can only be a value");
        refused.put(profile.records("data.${item.field}"), "records" + places);
        refused.put(profile.connId("${item.connection}"), "conn_id" + places);
        refused.put(profile.pagination(Pagination.cursor("next", "${item.cursor}")), "pagination.cursor_param"
                + places);
        refused.put(profile.url("https://api.example.com/c#${item.id}").body("id=${item.id}"), "the body is text, and"
                + " an item value cannot be put safely in text whose format the server does not know; give the body"
                + " as a JSON object or array");
        String before = p.toJson();

        refused.forEach((options, message) -> assertThatThrownBy(() -> p.sourceApi("Profile", options))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_api Profile: " + message));
        assertThat(p.toJson()).isEqualTo(before);

        p.sourceApi("Profile", profile.url("https://api.example.com/customers/${item.id}?region=${item.region}#top")
                .headers(Map.of("Authorization", "Bearer ${item.token}"))
                .params(Map.of("since", "${item.since}"))
                .body(Map.of("id", "${item.id}", "tags", List.of("${item.tag}"), "note", "for ${item.name}")));
        p.sourceApi("Host", profile.url("https://" + Interpolation.env("API_HOST") + "/customers/${item.id}"));
        p.sourceApi("Partial", profile.url("https://${item.host/customers/${item.id}"));
        p.sourceApi("Query", profile.url("https://api.example.com?id=${item.id}#top"));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void refusesAMappedRequestThatCheckpointsOrPacesSeveralItemsAtOnce() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef customers = customers(p);
        SourceApi orders = SourceApi.options().url("https://api.example.com/orders?customer=${item.id}");

        assertThatThrownBy(() -> p.sourceApi("Orders", orders.map(NodeMap.over(customers))
                .pagination(Pagination.offset(100).execution(PageExecution.options().checkpointEvery(10)))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_api Orders: a node that runs once per item cannot checkpoint every 10 pages: a"
                        + " checkpoint belongs to the node, and every item would overwrite it");
        assertThatThrownBy(() -> p.sourceApi("Orders", orders.map(NodeMap.over(customers).maxParallel(4))
                .pagination(Pagination.offset(100).execution(PageExecution.options().requestsPerSecond(2.5)))))
                .isInstanceOf(PipelineException.class)
                .hasMessage("source_api Orders: 2.5 requests per second paces one item's requests, so with 4 items at"
                        + " once the API would see up to 4 times that rate; set the map's max parallel to 1, and the"
                        + " rate holds across items");

        p.sourceApi("Paced", orders.map(NodeMap.over(customers).maxParallel(1))
                .pagination(Pagination.offset(100).execution(PageExecution.options().requestsPerSecond(2.5))));
        p.sourceApi("Server paced", orders.map(NodeMap.over(customers))
                .pagination(Pagination.offset(100).execution(PageExecution.options().requestsPerSecond(2.5))));
        p.sourceApi("Checkpointed", SourceApi.options().url("https://api.example.com/orders")
                .pagination(Pagination.offset(100).execution(PageExecution.options().checkpointEvery(10))));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
    }

    @Test
    void keepsTheMapWhenTheOtherOptionsAreSetAfterIt() {
        Pipeline p = Pipeline.builder("Shop").build();
        NodeMap map = NodeMap.over(customers(p));

        assertThat(SourceDb.options().map(map).query("SELECT 1").connId("shop").uri("postgres://db/shop")
                .schema(DatasetSchema.of(Column.of("id", DataType.int64()))).retries(1).map()).contains(map);
        assertThat(SourceApi.options().map(map).url("https://api.example.com").method("POST")
                .headers(Map.of("Accept", "application/json")).params(Map.of("a", "1")).body(Map.of("b", 2))
                .connId("api").records("data").sourceType("rest")
                .schema(DatasetSchema.of(Column.of("id", DataType.int64()))).pagination(Pagination.offset(10))
                .retries(1).map()).contains(map);
        assertThat(Code.python("output_data = rows").map(map).pythonPath("/usr/bin/python3").maxMemoryMb(256)
                .maxCpuTime(Duration.ofSeconds(30)).retries(1).map()).contains(map);
        assertThat(Code.typescript("output_data = rows").map(map).nodePath("/usr/bin/node").map()).contains(map);
        assertThat(SinkFile.options().map(map).path("/out.csv").format("json").compress("gzip").connId("lake")
                .retries(1).map()).contains(map);
        assertThat(SinkApi.options().map(map).url("https://api.example.com").method("PUT")
                .headers(Map.of("Accept", "application/json")).body("{{rows}}").connId("api").batchSize(5)
                .basicAuth("user", "password").retries(1).map()).contains(map);
        assertThat(SinkDb.options().map(map).table("t").mode(WriteMode.OVERWRITE).upsert("id").connId("shop")
                .uri("postgres://db/shop").truncate(false).createTable(false).tableEngine("MergeTree").retries(1)
                .map()).contains(map);
        NodeMap grouped = NodeMap.over(customers(p)).groupBy("region", "day");
        assertThat(grouped.maxItems(5).maxParallel(2).onItemFailure(OnItemFailure.SKIP).groupBy())
                .containsExactly("region", "day");
        assertThat(NodeMap.zip("a", customers(p)).groupBy("region").and("b", customers(p)).groupBy())
                .containsExactly("region");
    }

    @Test
    void refusesAMapTheServerCannotRead() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef customers = customers(p);

        assertThatThrownBy(() -> new NodeMap(Optional.of(customers), List.of(new NodeMap.Zipped("c", customers)),
                Optional.empty(), List.of(), OptionalInt.empty(), OptionalInt.empty(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a map runs over one collection or over zipped collections, not both");
        assertThatThrownBy(() -> new NodeMap(Optional.empty(), List.of(), Optional.empty(), List.of(),
                OptionalInt.empty(), OptionalInt.empty(), Optional.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a map needs the collection its items come from");
        assertThatThrownBy(() -> NodeMap.zip("", customers))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the name of a zipped collection is empty");
        assertThatThrownBy(() -> NodeMap.zip("customer", customers).and("customer", customers))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the zipped collections have the name customer twice");
        assertThatThrownBy(() -> NodeMap.over(customers).and("region", customers))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a map over one collection zips no other; start from NodeMap.zip(name, collection) to"
                        + " zip collections");
        assertThatThrownBy(() -> NodeMap.over(customers).key(" "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the item key \" \" is blank");
        assertThatThrownBy(() -> NodeMap.over(customers).groupBy(new String[0]))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("groupBy needs a column to split the input by");
        assertThatThrownBy(() -> NodeMap.over(customers).groupBy("region", " "))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the groupBy column \" \" is blank");
        assertThatThrownBy(() -> NodeMap.over(customers).groupBy("region", "day", "region"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the groupBy columns have region twice");
        String both = "a map has the key id or the groupBy columns [region], not both, because the values of the"
                + " columns name the items";
        assertThatThrownBy(() -> NodeMap.over(customers).key("id").groupBy("region"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(both);
        assertThatThrownBy(() -> NodeMap.over(customers).groupBy("region").key("id"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage(both);
        for (int count : new int[] {0, -1}) {
            assertThatThrownBy(() -> NodeMap.over(customers).maxItems(count))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the max items " + count + " is not at least 1");
            assertThatThrownBy(() -> NodeMap.over(customers).maxParallel(count))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the max parallel " + count + " is not at least 1");
        }
        NodeMap least = NodeMap.zip(" ", customers).and("customer", customers).key("id").maxItems(1).maxParallel(1);
        assertThat(least.collections()).containsExactly(customers, customers);
        assertThat(least.maxItems()).hasValue(1);
    }

    @Test
    void refusesANullValue() {
        Pipeline p = Pipeline.builder("Shop").build();
        DatasetRef customers = customers(p);

        assertThatThrownBy(() -> NodeMap.over(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("collection");
        assertThatThrownBy(() -> NodeMap.zip(null, customers))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("name");
        assertThatThrownBy(() -> NodeMap.zip("customer", customers).and("region", null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("collection");
        assertThatThrownBy(() -> NodeMap.over(customers).key(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("key");
        assertThatThrownBy(() -> NodeMap.over(customers).groupBy("region", null))
                .isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> NodeMap.over(customers).onItemFailure(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("onItemFailure");
        assertThatThrownBy(() -> SourceDb.options().map(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("map");
        assertThatThrownBy(() -> SourceApi.options().map(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("map");
        assertThatThrownBy(() -> Code.python("x").map(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("map");
    }

    private static DatasetRef customers(Pipeline p) {
        return p.sourceDb("Customers", SourceDb.options().query("SELECT id, region FROM customers").connId("shop"));
    }

    private static DatasetRef regions(Pipeline p) {
        return p.sourceDb("Regions", SourceDb.options().query("SELECT region FROM regions").connId("shop"));
    }
}
