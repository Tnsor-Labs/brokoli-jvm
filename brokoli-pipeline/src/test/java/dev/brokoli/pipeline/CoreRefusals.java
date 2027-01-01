package dev.brokoli.pipeline;

import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.ObjectNode;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;

import static dev.brokoli.pipeline.RefusalCase.BIND;
import static dev.brokoli.pipeline.RefusalCase.FETCH;
import static dev.brokoli.pipeline.RefusalCase.JSON;
import static dev.brokoli.pipeline.RefusalCase.PAGINATE;
import static dev.brokoli.pipeline.RefusalCase.PARTS;
import static dev.brokoli.pipeline.RefusalCase.SAVE;
import static dev.brokoli.pipeline.RefusalCase.STATEMENTS;
import static dev.brokoli.pipeline.RefusalCase.WAIT;
import static dev.brokoli.pipeline.RefusalCase.WRITE;
import static dev.brokoli.pipeline.RefusalCase.changed;
import static dev.brokoli.pipeline.RefusalCase.config;
import static dev.brokoli.pipeline.RefusalCase.edge;
import static dev.brokoli.pipeline.RefusalCase.node;
import static dev.brokoli.pipeline.RefusalCase.text;

final class CoreRefusals {

    private static final String POSTGRES = "postgres://db/shop";
    private static final String SQLITE = "sqlite:///data/shop.db";
    private static final String API = "https://api.example.com/customers";
    private static final String ITEM = "${item.id}";
    private static final String REGION = "${item.region}";
    private static final String ANY_ROWS = "row_count > 0";
    private static final Map<String, Object> RENAME = Map.of("type", "rename", "mapping", Map.of("a", "b"));
    private static final Transform CLEAN = Transform.options().rules(List.of(RENAME));

    private CoreRefusals() {
    }

    static List<RefusalCase> all(TaskProject project, TaskProject ports) {
        return Stream.of(graph(), edges(), conditions(), joinsAndUnions(), itemReferences(), sqlReferences(),
                        maps(), mappedSinks(), files(), tasks(project), ports(ports), groups(), applies(), configs(),
                        schemas(), databaseWrites(), partitions(), changes(), waits(), paginations(), profiles(),
                        dependencies(), plugins())
                .flatMap(Function.identity())
                .toList();
    }

    private static Stream<RefusalCase> graph() {
        return Stream.of(
                start("code", p -> p.code("Start", Code.python("output_data = rows"))),
                start("bash", p -> p.bash("Start", Bash.options().command("echo ready"))),
                start("wait", p -> p.wait("Start", Wait.fileExists("/in/ready"))),
                start("call", p -> p.call("Start", Call.pipeline("load-orders"))),
                start("plugin's action", p -> p.plugin("Start", Plugin.action("acme_refresh"))),
                text("a call with no pipeline", "load-orders", "", id -> shop(p -> {
                    read(p).then(p.call("After", Call.pipeline(id)));
                    p.call("Alone", Call.pipeline("clean-up"));
                })),
                changed("a pipeline with no node", () -> shop(CoreRefusals::read),
                        ir -> ir.putArray("nodes"),
                        () -> shop(p -> { })),
                changed("a pipeline with no source", () -> shop(p -> read(p).then(p.transform("Clean", CLEAN))),
                        ir -> {
                            ((ArrayNode) ir.path("nodes")).remove(0);
                            ir.putArray("edges");
                        },
                        () -> shop(p -> p.transform("Clean", CLEAN))),
                changed("a node with no edge",
                        () -> shop(p -> {
                            DatasetRef read = read(p);
                            read.then(p.transform("Clean", CLEAN));
                            read.then(log(p));
                        }),
                        ir -> ((ArrayNode) ir.path("edges")).remove(1),
                        () -> shop(p -> {
                            read(p).then(p.transform("Clean", CLEAN));
                            log(p);
                        })),
                text("two nodes with one id", "log_two", "log", key -> shop(p -> {
                    DatasetRef read = read(p);
                    read.then(p.sinkFile("One", SinkFile.options().path("/out/1.csv").nodeKey("log")));
                    read.then(p.sinkFile("Two", SinkFile.options().path("/out/2.csv").nodeKey(key)));
                })));
    }

    private static RefusalCase start(String type, Function<Pipeline, NodeRef> node) {
        return changed("a " + type + " that needs the output of a node that cannot start",
                () -> shop(p -> node.apply(p).then(p.transform("Clean", CLEAN))),
                ir -> ir.putArray("edges").addObject().put("from", "clean_1").put("to", "start_1"),
                () -> shop(p -> p.transform("Clean", CLEAN).then(node.apply(p))));
    }

    private static Stream<RefusalCase> edges() {
        return Stream.of(
                edgeOutOf("sink_file", "copy_1", p -> p.sinkFile("Copy", SinkFile.options().path("/out/copy.csv"))),
                edgeOutOf("sink_db", "copy_1",
                        p -> p.sinkDb("Copy", SinkDb.options().table("orders").connId("dwh"))),
                edgeOutOf("sink_api", "copy_1", p -> p.sinkApi("Copy", SinkApi.options().url(API))),
                edgeOutOf("notify", "copy_1", p -> p.notify("Copy", Notify.webhook("https://hooks.example.com/x"))),
                edge("an edge out of a migrate",
                        () -> shop(p -> migrateBesideRead(p, false)), "copy_1", "log_1",
                        () -> shop(p -> migrateBesideRead(p, true))),
                edgeInto("source_file",
                        p -> p.sourceFile("Orders", SourceFile.options().path("/in/orders.csv"))),
                edgeInto("source_db", CoreRefusals::orders),
                edgeInto("source_api", p -> p.sourceApi("Orders", SourceApi.options().url(API))),
                edgeInto("dbt", p -> p.dbt("Orders", Dbt.options())),
                edge("an edge into a migrate",
                        () -> shop(p -> migrateBesideRead(p, false)), "read_1", "copy_1",
                        () -> shop(p -> {
                            DatasetRef read = read(p);
                            read.then(log(p));
                            read.then(migrate(p, Migrate.options()));
                        })),
                edge("an edge that closes a cycle",
                        () -> shop(p -> read(p).then(p.transform("A", CLEAN)).then(p.transform("B", CLEAN))),
                        "b_1", "a_1",
                        () -> shop(p -> {
                            DatasetRef a = read(p).then(p.transform("A", CLEAN));
                            a.then(p.transform("B", CLEAN)).then(a);
                        })));
    }

    private static RefusalCase edgeOutOf(String type, String id, Function<Pipeline, NodeRef> sink) {
        return edge("an edge out of a " + type,
                () -> shop(p -> {
                    DatasetRef read = read(p);
                    read.then(sink.apply(p));
                    read.then(log(p));
                }),
                id, "log_1",
                () -> shop(p -> {
                    DatasetRef read = read(p);
                    NodeRef copy = read.then(sink.apply(p));
                    copy.then(read.then(log(p)));
                }));
    }

    private static RefusalCase edgeInto(String type, Function<Pipeline, NodeRef> source) {
        return edge("an edge into a " + type,
                () -> shop(p -> {
                    NodeRef log = read(p).then(log(p));
                    source.apply(p).then(log);
                }),
                "read_1", "orders_1",
                () -> shop(p -> read(p).then(source.apply(p))));
    }

    private static void migrateBesideRead(Pipeline p, boolean logTheCopy) {
        NodeRef log = read(p).then(log(p));
        DatasetRef copy = migrate(p, Migrate.options());
        if (logTheCopy) {
            copy.then(log);
        }
    }

    private static Stream<RefusalCase> conditions() {
        return Stream.of(
                edge("a condition with two inputs that routes",
                        () -> shop(p -> {
                            DatasetRef read = read(p);
                            orders(p).then(log(p));
                            gate(p, read, ANY_ROWS).when(p.transform("Clean", CLEAN));
                        }),
                        "orders_1", "gate_1",
                        () -> shop(p -> {
                            DatasetRef read = read(p);
                            ConditionRef gate = gate(p, read, ANY_ROWS);
                            orders(p).then(gate);
                            gate.when(p.transform("Clean", CLEAN));
                        })),
                changed("an edge of a condition that routes with no branch",
                        () -> shop(p -> {
                            ConditionRef gate = gate(p, read(p), ANY_ROWS);
                            gate.when(p.transform("Clean", CLEAN));
                            gate.otherwise(log(p));
                        }),
                        ir -> ((ObjectNode) ir.path("edges").get(2)).remove("condition"),
                        () -> shop(p -> {
                            ConditionRef gate = gate(p, read(p), ANY_ROWS);
                            gate.when(p.transform("Clean", CLEAN));
                            gate.then(log(p));
                        })),
                text("a condition that routes by a blank expression", ANY_ROWS, " ",
                        expression -> shop(p -> gate(p, read(p), expression).when(log(p)))),
                edge("a condition with two inputs beside a group",
                        () -> besideAGroup(p -> {
                            orders(p).then(log(p));
                            gate(p, read(p), ANY_ROWS);
                        }),
                        "orders_1", "gate_1",
                        () -> besideAGroup(p -> orders(p).then(gate(p, read(p), ANY_ROWS)))),
                changed("a condition with no input beside a group",
                        () -> besideAGroup(p -> {
                            DatasetRef read = read(p);
                            read.then(p.transform("Clean", CLEAN));
                            gate(p, read, ANY_ROWS).when(log(p));
                        }),
                        ir -> ((ArrayNode) ir.path("edges")).remove(1),
                        () -> besideAGroup(p -> {
                            read(p).then(p.transform("Clean", CLEAN));
                            p.conditionNode("Gate", Condition.options().expression(ANY_ROWS)).then(log(p));
                        })),
                changed("an edge of a condition with no branch beside a group",
                        () -> besideAGroup(p -> gate(p, read(p), ANY_ROWS).when(log(p))),
                        ir -> ((ObjectNode) ir.path("edges").get(1)).remove("condition"),
                        () -> besideAGroup(p -> gate(p, read(p), ANY_ROWS).then(log(p)))),
                text("a condition with a blank expression beside a group", ANY_ROWS, " ",
                        expression -> besideAGroup(p -> gate(p, read(p), expression))));
    }

    private static Pipeline besideAGroup(Consumer<Pipeline> nodes) {
        return shop(p -> {
            nodes.accept(p);
            p.group("Per customer", Group.options(NodeMap.over(customers(p))), g -> g.code("Load", script()));
        });
    }

    private static ConditionRef gate(Pipeline p, NodeRef input, String expression) {
        return p.conditionNode("Gate", input, Condition.options().expression(expression));
    }

    private static Stream<RefusalCase> joinsAndUnions() {
        DatasetSchema users = DatasetSchema.of(Column.of("id", DataType.int64()), Column.of("name", DataType.string()),
                Column.of("r_name", DataType.string()));
        DatasetSchema orders = DatasetSchema.of(Column.of("user_id", DataType.int64()),
                Column.of("name", DataType.string()));
        DatasetSchema textIds = DatasetSchema.of(Column.of("user_id", DataType.string()),
                Column.of("name", DataType.string()));
        Join onIds = Join.options().on("id", "user_id");
        return Stream.of(
                changed("a join on a key that is no column", () -> joined(users, orders, onIds),
                        ir -> config(ir, "merge_1").put("left_key", "user"),
                        () -> joined(users, orders, Join.options().on("user", "user_id"))),
                changed("a join on keys of two types", () -> joined(users, orders, onIds),
                        ir -> ((ObjectNode) config(ir, "orders_1").path("schema").path("columns").get(0).path("type"))
                                .put("kind", "string"),
                        () -> joined(users, textIds, onIds)),
                changed("a join whose error policy meets a column of both inputs",
                        () -> joined(users, orders, onIds.collisionPolicy(CollisionPolicy.PREFIX)),
                        ir -> config(ir, "merge_1").put("collision_policy", "error"),
                        () -> joined(users, orders, onIds.collisionPolicy(CollisionPolicy.ERROR))),
                text("a join that writes one column twice", "o", "r",
                        alias -> joined(users, orders, onIds.rightAlias(alias))),
                changed("a join with the alias policy and no alias",
                        () -> joined(users, orders, onIds.rightAlias("o")),
                        ir -> config(ir, "merge_1").remove("right_alias"),
                        () -> joined(users, orders, onIds.collisionPolicy(CollisionPolicy.ALIAS))),
                text("a join with a blank alias", "o", " ",
                        alias -> joined(users, orders, onIds.rightAlias(alias))),
                edge("a join with three inputs",
                        () -> shop(p -> {
                            orders(p).then(log(p));
                            p.join("Merge", read(p), customers(p, "Others"), onIds);
                        }),
                        "orders_1", "merge_1",
                        () -> shop(p -> orders(p).then(p.join("Merge", read(p), customers(p, "Others"), onIds)))),
                changed("a join of a node with itself",
                        () -> shop(p -> {
                            DatasetRef read = read(p);
                            DatasetRef orderRows = orders(p);
                            orderRows.then(log(p));
                            p.join("Merge", read, orderRows, onIds);
                        }),
                        ir -> ((ArrayNode) ir.path("edges")).remove(2),
                        () -> shop(p -> {
                            DatasetRef read = read(p);
                            p.join("Merge", read, read, onIds);
                        })),
                changed("a union of one input",
                        () -> shop(p -> {
                            DatasetRef read = read(p);
                            DatasetRef orderRows = orders(p);
                            orderRows.then(log(p));
                            p.union("All", read, orderRows);
                        }),
                        ir -> ((ArrayNode) ir.path("edges")).remove(2),
                        () -> shop(p -> {
                            DatasetRef read = read(p);
                            p.union("All", read, read);
                        })));
    }

    private static Pipeline joined(DatasetSchema left, DatasetSchema right, Join options) {
        return shop(p -> p.join("Merge",
                p.sourceDb("Users", SourceDb.options().query("SELECT 1").connId("shop").schema(left)),
                p.sourceDb("Orders", SourceDb.options().query("SELECT 1").connId("shop").schema(right)),
                options));
    }

    private static Stream<RefusalCase> sqlReferences() {
        return Stream.of(
                query("a query with a parameter inside a longer literal",
                        "WHERE name LIKE CONCAT('%', '${param.name}', '%')", "WHERE name LIKE '%${param.name}%'"),
                query("a query with a parameter after a doubled quote",
                        "WHERE a = 'it''s' AND b = '${param.name}'", "WHERE a = 'it''s ${param.name}'"),
                query("a query with a parameter inside a longer literal with a prefix",
                        "WHERE a = N'${param.name}' OR a = E'${param.name}'", "WHERE a = N'x${param.name}'"),
                query("a query with a parameter inside a longer double-quoted literal",
                        "WHERE a = \"${param.name}\"", "WHERE a = \"x${param.name}\""),
                query("a query with a parameter inside a literal that is never closed",
                        "WHERE a = '${param.name}'", "WHERE a = '${param.name}"),
                query("a query with a parameter inside a longer literal after a line comment",
                        "SELECT 1 -- it's 'x${param.name}'\nWHERE a = '${param.name}'",
                        "SELECT 1 -- it's\nWHERE a = 'x${param.name}'"),
                query("a query with a parameter inside a longer literal after a comment",
                        "SELECT 1 /* it's 'x${param.name}' */ WHERE a = '${param.name}'",
                        "SELECT 1 /* it's */ WHERE a = 'x${param.name}'"),
                text("a query with an item value inside a longer literal", "WHERE a = '${item.id}'",
                        "WHERE a = 'x${item.id}'", query -> shop(p -> p.sourceDb("Orders", SourceDb.options()
                                .query(query).connId("shop").map(NodeMap.over(read(p)))))),
                text("a migrate with a parameter inside a longer literal", "WHERE a = '${param.name}'",
                        "WHERE a = 'x${param.name}'",
                        query -> shop(p -> p.migrate("Copy", Migrate.options().sourceConnId("oltp").query(query)
                                .targetConnId("dwh").table("t")))),
                text("a query with a parameter as a name in backticks", BIND, "SELECT * FROM `orders`",
                        "SELECT * FROM `${param.table}`",
                        query -> shop(p -> p.sourceDb("Orders", SourceDb.options().query(query).connId("shop")))));
    }

    private static RefusalCase query(String name, String good, String bad) {
        return text(name, good, bad,
                query -> shop(p -> p.sourceDb("Orders", SourceDb.options().query(query).connId("shop"))));
    }

    private static Stream<RefusalCase> itemReferences() {
        return Stream.of(
                text("an item reference in a source_db that runs once", "SELECT 1", "SELECT " + ITEM,
                        query -> shop(p -> p.sourceDb("Orders", SourceDb.options().query(query).connId("shop")))),
                text("an item reference in a source_api that runs once", API, API + "/" + ITEM,
                        url -> shop(p -> p.sourceApi("Fetch", SourceApi.options().url(url)))),
                text("an item reference in a url with no host", API + "/" + ITEM, "/customers/" + ITEM,
                        url -> perCustomer(api -> api.url(url))),
                text("an item reference in the host of a url", API + "/" + ITEM, "https://" + ITEM + "/customers",
                        url -> perCustomer(api -> api.url(url))),
                text("an item reference in the fragment of a url", API + "/" + ITEM, API + "#" + ITEM,
                        url -> perCustomer(api -> api.url(url))),
                text("an item reference in the name of a header", "X-Customer", ITEM,
                        header -> perCustomer(api -> api.headers(Map.of(header, "1")))),
                text("an item reference in the name of a param", "customer", ITEM,
                        param -> perCustomer(api -> api.params(Map.of(param, "1")))),
                text("an item reference in a body that is text", "every customer", "customer " + ITEM,
                        body -> perCustomer(api -> api.method("POST").body(body))),
                text("an item reference in the name of a body field", "customer", ITEM,
                        field -> perCustomer(api -> api.method("POST").body(Map.of(field, 1)))),
                text("an item reference in another setting of a source_api", "data", ITEM,
                        records -> perCustomer(api -> api.records(records))),
                text("an item reference in the value path of a scalar response", "data", ITEM,
                        valuePath -> shop(p -> p.sourceApi("Fetch", SourceApi.scalar(valuePath).url(API)
                                .map(NodeMap.over(customers(p)))))),
                text("an item reference in an artifact response", API, API + "/" + ITEM,
                        url -> shop(p -> p.sourceApi("Fetch", SourceApi.artifact().url(url)))));
    }

    private static Stream<RefusalCase> maps() {
        PageExecution inParallel = PageExecution.options().maxConcurrency(2);
        PageExecution paced = PageExecution.options().requestsPerSecond(5);
        return Stream.of(
                changed("a mapped source_api that checkpoints", () -> paged(inParallel, 1),
                        ir -> ((ObjectNode) config(ir, "fetch_1").path("execution")).put("checkpoint_every", 5),
                        () -> paged(inParallel.checkpointEvery(5), 1)),
                changed("a mapped source_api that paces more than one item at once", () -> paged(paced, 1),
                        ir -> map(ir, "fetch_1").put("max_parallel", 2),
                        () -> paged(paced, 2)),
                changed("a map over at most no item", () -> scored(map -> map.maxItems(1)),
                        ir -> map(ir, "score_1").put("max_items", 0),
                        () -> scored(map -> map.maxItems(0))),
                changed("a map that runs no item at once", () -> scored(map -> map.maxParallel(1)),
                        ir -> map(ir, "score_1").put("max_parallel", 0),
                        () -> scored(map -> map.maxParallel(0))),
                text("a map with a blank key", "customer", " ", key -> scored(map -> map.key(key))));
    }

    private static Stream<RefusalCase> mappedSinks() {
        UnaryOperator<NodeMap> perRegion = map -> map.groupBy("region");
        SinkFile file = SinkFile.options().path(REGION + ".csv");
        SinkDb upsert = SinkDb.options().table("t").connId("shop").upsert("id");
        SinkApi push = SinkApi.options().url(API);
        return Stream.of(
                changed("columns to group by in a node that is no sink", () -> scored(map -> map),
                        ir -> map(ir, "score_1").put("group_by", "region"),
                        () -> scored(perRegion)),
                changed("columns to group by and a key", () -> written(file, map -> map.groupBy("region")),
                        ir -> map(ir, "write_1").put("key", "id"),
                        () -> written(file, map -> map.groupBy("region").key("id"))),
                changed("no column to group by", () -> written(file, perRegion),
                        ir -> map(ir, "write_1").putArray("group_by"),
                        () -> written(file, map -> map.groupBy(new String[0]))),
                text("a blank column to group by", "region", " ", column -> written(file, map -> map.groupBy(column))),
                text("a column to group by twice", "day", "region",
                        column -> written(file, map -> map.groupBy("region", column))),
                changed("a mapped sink over two collections", () -> written(file, map -> map),
                        ir -> map(ir, "write_1").putObject("over").put("a", "customers_1").put("b", "customers_1"),
                        () -> shop(p -> {
                            DatasetRef customers = customers(p);
                            p.sinkFile("Write", file.map(NodeMap.zip("a", customers).and("b", customers)));
                        })),
                text("a mapped sink_file whose path is the same for every item", REGION + ".csv", "a.csv",
                        path -> written(file.path(path), perRegion)),
                text("an item reference in another setting of a sink_file", "lake", REGION,
                        connId -> written(file.connId(connId), perRegion)),
                text("an item reference in a sink_file that runs once", "a.csv", REGION + ".csv",
                        path -> shop(p -> read(p).then(p.sinkFile("Write", SinkFile.options().path(path))))),
                changed("a mapped sink_db that appends", () -> loaded(upsert),
                        ir -> config(ir, "load_1").put("mode", "append").remove("key_columns"),
                        () -> loaded(upsert.mode(WriteMode.APPEND))),
                changed("a mapped sink_db that creates its table", () -> loaded(upsert.createTable(false)),
                        ir -> config(ir, "load_1").put("create_table", true),
                        () -> loaded(upsert.createTable(true))),
                changed("a mapped sink_db that truncates its table", () -> loaded(upsert.truncate(false)),
                        ir -> config(ir, "load_1").put("truncate", true),
                        () -> loaded(upsert.truncate(true))),
                text("an item reference in a mapped sink_db", "t", "t_" + REGION, table -> loaded(upsert.table(table))),
                text("an item reference in a sink_db that runs once", "t", "t_" + REGION, table -> shop(p ->
                        read(p).then(p.sinkDb("Load", SinkDb.options().table(table).connId("shop"))))),
                text("an item reference in the host of a sink_api's url", API, "https://" + REGION + "/customers",
                        url -> pushed(push.url(url))),
                text("an item reference in the name of a sink_api's header", "X-Region", REGION,
                        header -> pushed(push.headers(Map.of(header, "1")))),
                text("an item reference in the name of a sink_api's body field", "region", REGION,
                        field -> pushed(push.body(Map.of(field, "{{rows}}")))),
                text("an item reference in another setting of a sink_api", "api", REGION,
                        connId -> pushed(push.connId(connId))),
                text("an item reference in a sink_api that runs once", API, API + "/" + REGION, url -> shop(p ->
                        read(p).then(p.sinkApi("Push", SinkApi.options().url(url))))));
    }

    private static Pipeline written(SinkFile options, UnaryOperator<NodeMap> map) {
        return shop(p -> p.sinkFile("Write", options.map(map.apply(NodeMap.over(customers(p))))));
    }

    private static Pipeline loaded(SinkDb options) {
        return shop(p -> p.sinkDb("Load", options.map(NodeMap.over(customers(p)).groupBy("area"))));
    }

    private static Pipeline pushed(SinkApi options) {
        return shop(p -> p.sinkApi("Push", options.map(NodeMap.over(customers(p)).groupBy("area"))));
    }

    private static Stream<RefusalCase> files() {
        return Stream.of(
                text("a picked file with a wildcard in a directory", "inbound/*.csv", "in*/a.csv",
                        CoreRefusals::picked),
                text("a picked file with no file name", "inbound/*.csv", "inbound/", CoreRefusals::picked),
                text("a file that moves to a blank directory", "archive/", " ", CoreRefusals::archived),
                text("a file that moves to a directory above", "archive/", "../archive", CoreRefusals::archived),
                text("a file that moves to the directory it is read from", "archive/", "./inbound//",
                        CoreRefusals::archived),
                changed("a file that moves in a group",
                        () -> grouped(g -> g.sourceFile("Read", SourceFile.options().path("inbound/a.csv"))),
                        ir -> config(node(ir, "per_customer_1"), "read_1").putObject("after_read")
                                .put("move_to", "archive/"),
                        () -> grouped(g -> g.sourceFile("Read", SourceFile.options().path("inbound/a.csv")
                                .afterRead(AfterRead.moveTo("archive/"))))));
    }

    private static Pipeline picked(String path) {
        return shop(p -> p.sourceFile("Read", SourceFile.options().path(path).pick(FilePick.NEWEST)));
    }

    private static Pipeline archived(String directory) {
        return shop(p -> p.sourceFile("Read", SourceFile.options().path("inbound/a.csv")
                .afterRead(AfterRead.moveTo(directory))));
    }

    private static ObjectNode map(ObjectNode ir, String id) {
        return (ObjectNode) config(ir, id).path("map");
    }

    private static Pipeline perCustomer(UnaryOperator<SourceApi> options) {
        return shop(p -> {
            DatasetRef customers = customers(p);
            p.sourceApi("Fetch", options.apply(SourceApi.options().url(API).map(NodeMap.over(customers))));
        });
    }

    private static Pipeline paged(PageExecution execution, int maxParallel) {
        return shop(p -> {
            DatasetRef customers = customers(p);
            p.sourceApi("Fetch", SourceApi.options().url(API)
                    .pagination(Pagination.offset(100).execution(execution))
                    .map(NodeMap.over(customers).maxParallel(maxParallel)));
        });
    }

    private static Pipeline scored(UnaryOperator<NodeMap> map) {
        return shop(p -> {
            DatasetRef customers = customers(p);
            p.code("Score", script().map(map.apply(NodeMap.over(customers))));
        });
    }

    private static Stream<RefusalCase> tasks(TaskProject project) {
        return Stream.of(
                changed("a task with an input port that no edge leads to", () -> firstTask(project, "emit"),
                        ir -> ((ObjectNode) node(ir, "emit_1").path("interface")).putObject("inputs")
                                .putObject("input").putObject("value").put("kind", "dataset"),
                        () -> firstTask(project, "score")),
                changed("a mapped task with an artifact output and no input port", () -> mappedTask(project, "report"),
                        ir -> ((ObjectNode) node(ir, "report_1").path("interface")).putObject("inputs"),
                        () -> mappedTask(project, "emit")));
    }

    private static Stream<RefusalCase> ports(TaskProject project) {
        return Stream.of(
                changed("an edge that names no output of a task with several",
                        () -> split(project, (p, parts) -> parts.output("refunds").then(cleaned(p))),
                        ir -> edgeTo(ir, "clean_1").remove("from_port"),
                        () -> split(project, (p, parts) -> parts.then(cleaned(p)))),
                changed("an output the task does not have",
                        () -> split(project, (p, parts) -> parts.output("refunds").then(cleaned(p))),
                        ir -> edgeTo(ir, "clean_1").put("from_port", "returns"),
                        () -> split(project, (p, parts) -> parts.output("returns").then(cleaned(p)))),
                changed("an edge that names no input of a task with several",
                        () -> split(project, (p, parts) -> p.task(PortRulesTest.class, "either",
                                parts.output("orders"))),
                        ir -> edgeTo(ir, "either_1").remove("to_port"),
                        () -> split(project, (p, parts) -> parts.output("orders")
                                .then(p.task(PortRulesTest.class, "either")))),
                changed("an input the task does not have",
                        () -> split(project, (p, parts) -> p.task(PortRulesTest.class, "either",
                                TaskNode.options().input("paid", parts.output("orders")))),
                        ir -> edgeTo(ir, "either_1").put("to_port", "payed"),
                        () -> split(project, (p, parts) -> p.task(PortRulesTest.class, "either",
                                TaskNode.options().input("payed", parts.output("orders"))))),
                changed("a task with no node for a required input",
                        () -> split(project, (p, parts) -> p.task(PortRulesTest.class, "both",
                                parts.output("orders"), parts.output("refunds"))),
                        ir -> ir.withArray("edges").remove(ir.path("edges").size() - 1),
                        () -> split(project, (p, parts) -> p.task(PortRulesTest.class, "both",
                                parts.output("orders")))),
                changed("two nodes into one named input",
                        () -> split(project, (p, parts) -> p.task(PortRulesTest.class, "both",
                                parts.output("orders"), parts.output("refunds"))),
                        ir -> ir.withArray("edges").addObject().put("from", "payments_1").put("to", "both_1")
                                .put("to_port", "paid"),
                        () -> split(project, (p, parts) -> p.task(PortRulesTest.class, "both",
                                TaskNode.options().input("paid", parts), parts.output("orders"),
                                parts.output("refunds")))),
                changed("two outputs into the one input of a task",
                        () -> split(project, (p, parts) -> parts.output("orders")
                                .then(p.task(PortRulesTest.class, "count"))),
                        ir -> ir.withArray("edges").addObject().put("from", "parts_1").put("to", "count_1")
                                .put("from_port", "refunds"),
                        () -> split(project, (p, parts) -> parts.output("refunds").then(parts.output("orders")
                                .then(p.task(PortRulesTest.class, "count"))))),
                changed("a named output into a node that runs once per item",
                        () -> split(project, (p, parts) -> p.task(PortRulesTest.class, "count", TaskNode.options()
                                .map(NodeMap.over(parts.output("orders").then(cleaned(p)))))),
                        ir -> {
                            config(ir, "count_1").withObject("map").put("over", "parts_1");
                            edgeTo(ir, "count_1").put("from", "parts_1").put("from_port", "orders");
                        },
                        () -> split(project, (p, parts) -> p.task(PortRulesTest.class, "count", TaskNode.options()
                                .map(NodeMap.over(parts.output("orders")))))),
                changed("a task with several outputs that runs once per item",
                        () -> perPayment(project, "count"),
                        ir -> nameTheOutputs(node(ir, "count_1")), () -> perPayment(project, "parts")),
                changed("a task with several inputs that runs once per item",
                        () -> perPayment(project, "count"),
                        ir -> edgeTo(ir, "count_1").put("to_port", "input"), () -> perPayment(project, "both")),
                changed("a task with several outputs in a group",
                        () -> paymentGroup(project, g -> g.task(PortRulesTest.class, "count")),
                        ir -> nameTheOutputs((ObjectNode) node(ir, "each_1").path("nodes").path(0)),
                        () -> paymentGroup(project, g -> g.task(PortRulesTest.class, "parts"))),
                changed("a task with several inputs in a group",
                        () -> paymentGroup(project, g -> cleaned(g).then(g.task(PortRulesTest.class, "count"))),
                        ir -> ((ObjectNode) node(ir, "each_1").path("edges").path(0)).put("to_port", "input"),
                        () -> paymentGroup(project, g -> g.task(PortRulesTest.class, "either", cleaned(g)))));
    }

    private static Pipeline split(TaskProject project, BiConsumer<Pipeline, NodeRef> nodes) {
        Pipeline p = Pipeline.builder("Shop").project(project).build();
        nodes.accept(p, p.task(PortRulesTest.class, "parts", payments(p)));
        return p;
    }

    private static Pipeline perPayment(TaskProject project, String method) {
        Pipeline p = Pipeline.builder("Shop").project(project).build();
        p.task(PortRulesTest.class, method, TaskNode.options().map(NodeMap.over(payments(p))));
        return p;
    }

    private static Pipeline paymentGroup(TaskProject project, Consumer<Pipeline> body) {
        Pipeline p = Pipeline.builder("Shop").project(project).build();
        p.group("Each", Group.options(NodeMap.over(payments(p))), body);
        return p;
    }

    private static DatasetRef payments(Pipeline p) {
        return p.sourceFile("Payments", SourceFile.options().path("/data/payments.csv"));
    }

    private static DatasetRef cleaned(Pipeline p) {
        return p.transform("Clean", CLEAN);
    }

    private static ObjectNode edgeTo(ObjectNode ir, String id) {
        return (ObjectNode) ir.path("edges").valueStream().filter(edge -> edge.path("to").stringValue().equals(id))
                .findFirst().orElseThrow();
    }

    private static void nameTheOutputs(ObjectNode task) {
        ObjectNode outputs = task.withObject("interface").withObject("outputs");
        outputs.set("orders", outputs.path("result").deepCopy());
        outputs.set("refunds", outputs.remove("result"));
    }

    private static Pipeline firstTask(TaskProject project, String method) {
        Pipeline p = Pipeline.builder("Shop").project(project).build();
        p.task(MappedTaskTest.class, method);
        return p;
    }

    private static Pipeline mappedTask(TaskProject project, String method) {
        Pipeline p = Pipeline.builder("Shop").project(project).build();
        p.task(MappedTaskTest.class, method, TaskNode.options().map(NodeMap.over(customers(p))));
        return p;
    }

    private static Stream<RefusalCase> groups() {
        return Stream.of(
                changed("a group with no node", () -> grouped(g -> g.code("Read", script())),
                        ir -> node(ir, "per_customer_1").putArray("nodes"),
                        () -> grouped(g -> { })),
                changed("a node of a group that runs once per item",
                        () -> grouped(g -> g.code("Read", script()).then(g.code("Load", script()))),
                        ir -> config(node(ir, "per_customer_1"), "load_1").putObject("map").put("over", "read_1"),
                        () -> grouped(g -> {
                            NodeRef read = g.code("Read", script());
                            g.code("Load", script().map(NodeMap.over(read)));
                        })),
                changed("a group that starts at two nodes", () -> grouped(g -> triangle(g, true, true)),
                        ir -> ((ArrayNode) node(ir, "per_customer_1").path("edges")).remove(0),
                        () -> grouped(g -> triangle(g, false, true))),
                changed("a group that ends at two nodes", () -> grouped(g -> triangle(g, true, true)),
                        ir -> ((ArrayNode) node(ir, "per_customer_1").path("edges")).remove(2),
                        () -> grouped(g -> triangle(g, true, false))),
                edge("an edge into a node of a group", () -> grouped(g -> g.code("Read", script())),
                        "customers_1", "read_1",
                        () -> grouped((customers, g) -> customers.then(g.code("Read", script())))),
                edge("an edge out of a node of a group",
                        () -> {
                            Pipeline p = grouped(g -> g.code("Read", script()));
                            customers(p, "Others").then(log(p));
                            return p;
                        },
                        "read_1", "log_1",
                        () -> {
                            NodeRef[] inner = new NodeRef[1];
                            Pipeline p = grouped(g -> inner[0] = g.code("Read", script()));
                            inner[0].then(log(p));
                            return p;
                        }),
                oneInputMoreInGroup("a join with three inputs in a group", "merge_1", item ->
                        item.group().join("Merge", item.read(), item.left(), Join.options().on("id"))),
                oneInputMoreInGroup("a contract_gate with two inputs in a group", "check_1", item ->
                        item.group().contractGate("Check", item.left(), ContractGate.options().contract(contract()))),
                oneInputMoreInGroup("a condition with two inputs in a group", "gate_1", item ->
                        gate(item.group(), item.left(), ANY_ROWS)),
                changed("a contract_gate in a group where two edges meet that are no branches",
                        () -> grouped(g -> meetAfterGate(g, ConditionRef::when, ConditionRef::otherwise)),
                        ir -> node(ir, "per_customer_1").path("edges").values()
                                .forEach(edge -> ((ObjectNode) edge).remove("condition")),
                        () -> grouped(g -> meetAfterGate(g, NodeRef::then, NodeRef::then))));
    }

    private static RefusalCase oneInputMoreInGroup(String name, String to, Function<ItemNodes, NodeRef> node) {
        return changed(name, () -> grouped(g -> readBeside(g, node, false)),
                ir -> node(ir, "per_customer_1").withArray("edges").addObject().put("from", "right_1").put("to", to),
                () -> grouped(g -> readBeside(g, node, true)));
    }

    private static void readBeside(Pipeline g, Function<ItemNodes, NodeRef> node, boolean rightToNode) {
        NodeRef read = g.code("Read", script());
        NodeRef left = g.code("Left", script());
        NodeRef right = g.code("Right", script());
        NodeRef load = g.code("Load", script());
        read.then(left);
        read.then(right);
        NodeRef added = node.apply(new ItemNodes(g, read, left));
        if (rightToNode) {
            right.then(added);
        }
        added.then(load);
        right.then(load);
    }

    private static void meetAfterGate(Pipeline g, BiConsumer<ConditionRef, NodeRef> toLeft,
            BiConsumer<ConditionRef, NodeRef> toRight) {
        ConditionRef gate = g.conditionNode("Gate", Condition.options().expression(ANY_ROWS));
        NodeRef left = g.code("Left", script());
        NodeRef right = g.code("Right", script());
        toLeft.accept(gate, left);
        toRight.accept(gate, right);
        NodeRef check = g.contractGate("Check", ContractGate.options().contract(contract()));
        left.then(check);
        right.then(check);
    }

    private record ItemNodes(Pipeline group, NodeRef read, NodeRef left) {
    }

    private static void triangle(Pipeline g, boolean readToCheck, boolean checkToLoad) {
        NodeRef read = g.code("Read", script());
        NodeRef check = g.code("Check", script());
        NodeRef load = g.code("Load", script());
        if (readToCheck) {
            read.then(check);
        }
        read.then(load);
        if (checkToLoad) {
            check.then(load);
        }
    }

    private static Pipeline grouped(Consumer<Pipeline> body) {
        return grouped((customers, g) -> body.accept(g));
    }

    private static Pipeline grouped(BiConsumer<DatasetRef, Pipeline> body) {
        return shop(p -> {
            DatasetRef customers = customers(p);
            p.group("Per customer", Group.options(NodeMap.over(customers)), g -> body.accept(customers, g));
        });
    }

    private static Stream<RefusalCase> applies() {
        ApplyPipelines options = ApplyPipelines.options();
        return Stream.of(
                changed("an apply_pipelines of more than 1000 pipelines", () -> applied(options.maxPipelines(1000)),
                        ir -> config(ir, "apply_1").put("max_pipelines", 1001),
                        () -> applied(options.maxPipelines(1001))),
                changed("an apply_pipelines of no pipeline", () -> applied(options.maxPipelines(1)),
                        ir -> config(ir, "apply_1").put("max_pipelines", 0),
                        () -> applied(options.maxPipelines(0))),
                changed("an apply_pipelines of more than 500 nodes each", () -> applied(options.maxNodes(500)),
                        ir -> config(ir, "apply_1").put("max_nodes", 501),
                        () -> applied(options.maxNodes(501))),
                changed("an apply_pipelines of no node each", () -> applied(options.maxNodes(1)),
                        ir -> config(ir, "apply_1").put("max_nodes", 0),
                        () -> applied(options.maxNodes(0))),
                changed("two apply_pipelines",
                        () -> shop(p -> {
                            DatasetRef read = read(p);
                            p.applyPipelines("Apply", read, options);
                            p.transform("Again", read, CLEAN);
                        }),
                        ir -> node(ir, "again_1").put("type", "apply_pipelines"),
                        () -> shop(p -> {
                            DatasetRef read = read(p);
                            p.applyPipelines("Apply", read, options);
                            p.applyPipelines("Again", read, options);
                        })),
                changed("an apply_pipelines in a group",
                        () -> grouped(g -> g.transform("Apply", g.code("Read", script()), CLEAN)),
                        ir -> node(node(ir, "per_customer_1"), "apply_1").put("type", "apply_pipelines"),
                        () -> grouped(g -> g.applyPipelines("Apply", g.code("Read", script()), options))),
                edge("an apply_pipelines with two inputs",
                        () -> shop(p -> {
                            orders(p).then(log(p));
                            p.applyPipelines("Apply", read(p), options);
                        }),
                        "orders_1", "apply_1",
                        () -> shop(p -> orders(p).then(p.applyPipelines("Apply", read(p), options)))));
    }

    private static Pipeline applied(ApplyPipelines options) {
        return shop(p -> p.applyPipelines("Apply", read(p), options));
    }

    private static Stream<RefusalCase> configs() {
        return Stream.of(
                text("a sink_api body with no rows", "{{rows}}", "rows", rows -> shop(p ->
                        read(p).then(p.sinkApi("Push", SinkApi.options().url(API).body(Map.of("records", rows)))))),
                changed("a contract_gate contract with no rules", () -> gated(contract()),
                        ir -> ((ObjectNode) config(ir, "check_1").path("contract")).remove("rules"),
                        () -> {
                            Map<String, Object> partial = contract();
                            partial.remove("rules");
                            return gated(partial);
                        }),
                edge("a contract_gate with two inputs",
                        () -> shop(p -> {
                            orders(p).then(log(p));
                            p.contractGate("Check", read(p), ContractGate.options().contract(contract()));
                        }),
                        "orders_1", "check_1",
                        () -> shop(p -> orders(p).then(
                                p.contractGate("Check", read(p), ContractGate.options().contract(contract()))))),
                changed("a contract_gate with no input",
                        () -> shop(p -> {
                            DatasetRef read = read(p);
                            read.then(p.transform("Clean", CLEAN));
                            p.contractGate("Check", read, ContractGate.options().contract(contract())).then(log(p));
                        }),
                        ir -> ((ArrayNode) ir.path("edges")).remove(1),
                        () -> shop(p -> {
                            read(p).then(p.transform("Clean", CLEAN));
                            p.contractGate("Check", ContractGate.options().contract(contract())).then(log(p));
                        })),
                changed("a rename rule with no mapping", () -> cleaned(RENAME),
                        ir -> ((ObjectNode) config(ir, "clean_1").path("rules").get(0)).remove("mapping"),
                        () -> cleaned(Map.of("type", "rename"))),
                changed("a rename rule with a from and no to", () -> cleaned(RENAME),
                        ir -> ((ObjectNode) config(ir, "clean_1").path("rules").get(0)).put("from", "a")
                                .remove("mapping"),
                        () -> cleaned(Map.of("type", "rename", "from", "a"))),
                changed("a script with no memory", () -> coded(script().maxMemoryMb(256)),
                        ir -> config(ir, "score_1").put("max_memory_mb", 0),
                        () -> coded(script().maxMemoryMb(0))),
                changed("a script with a negative CPU time", () -> coded(script().maxCpuTime(Duration.ofSeconds(10))),
                        ir -> config(ir, "score_1").put("max_cpu_seconds", -1),
                        () -> coded(script().maxCpuTime(Duration.ofSeconds(-1)))),
                changed("a script with no CPU time", () -> coded(script().maxCpuTime(Duration.ofSeconds(10))),
                        ir -> config(ir, "score_1").put("max_cpu_seconds", 0),
                        () -> coded(script().maxCpuTime(Duration.ZERO))),
                changed("a script with a zero timeout", () -> coded(script().timeout(Duration.ofSeconds(10))),
                        ir -> config(ir, "score_1").put("timeout", 0),
                        () -> coded(script().timeout(Duration.ZERO))),
                changed("a script with a negative timeout", () -> coded(script().timeout(Duration.ofSeconds(10))),
                        ir -> config(ir, "score_1").put("timeout", -1),
                        () -> coded(script().timeout(Duration.ofSeconds(-1)))));
    }

    private static Pipeline gated(Map<String, ?> contract) {
        return shop(p -> p.contractGate("Check", read(p), ContractGate.options().contract(contract)));
    }

    private static Map<String, Object> contract() {
        return new LinkedHashMap<>(Map.of(
                "ir_version", "1.0",
                "contract", Map.of("id", "orders", "version", "1"),
                "input", Map.of("kind", "record-stream"),
                "rules", List.of(Map.of("id", "email-valid", "kind", "record", "path", "$.email",
                        "predicate", Map.of("op", "format", "format", "email"),
                        "on_breach", Map.of("action", "quarantine")))));
    }

    private static Pipeline cleaned(Map<String, ?> rule) {
        return shop(p -> p.transform("Clean", read(p), Transform.options().rules(List.of(rule))));
    }

    private static Pipeline coded(Code options) {
        return shop(p -> p.code("Score", read(p), options));
    }

    private static Stream<RefusalCase> schemas() {
        return Stream.of(
                text("a dataset column with no name", "total", "", name -> typed(name, DataType.int64())),
                text("two dataset columns with one name", "total", "id", name -> typed(name, DataType.int64())),
                changed("a decimal with no precision", () -> typed("total", DataType.decimal(10, 0)),
                        ir -> decimal(ir).put("precision", 0),
                        () -> typed("total", DataType.decimal(0, 0))),
                changed("a decimal with a negative scale", () -> typed("total", DataType.decimal(10, 2)),
                        ir -> decimal(ir).put("scale", -1),
                        () -> typed("total", DataType.decimal(10, -1))),
                changed("a decimal whose scale is over its precision", () -> typed("total", DataType.decimal(10, 2)),
                        ir -> decimal(ir).put("scale", 11),
                        () -> typed("total", DataType.decimal(10, 11))));
    }

    private static ObjectNode decimal(ObjectNode ir) {
        return (ObjectNode) config(ir, "orders_1").path("schema").path("columns").get(1).path("type");
    }

    private static Pipeline typed(String name, DataType type) {
        return shop(p -> p.sourceDb("Orders", SourceDb.options().query("SELECT 1").connId("shop")
                .schema(DatasetSchema.of(Column.of("id", DataType.int64()), Column.of(name, type)))));
    }

    private static Stream<RefusalCase> databaseWrites() {
        return Stream.of(
                text("an upsert by a sink_db into ClickHouse", POSTGRES, "clickhouse://db/shop", uri -> shop(p ->
                        read(p).then(p.sinkDb("Load", SinkDb.options().table("t").uri(uri).upsert("id"))))),
                text("an upsert by a migrate into ClickHouse", WRITE, POSTGRES, "clickhouse://db/shop",
                        uri -> shop(p -> p.migrate("Copy", Migrate.options().sourceConnId("oltp").query("SELECT 1")
                                .table("t").targetUri(uri).upsert("id")))),
                text("a dedup policy SQLite does not know in a sink_db", STATEMENTS, POSTGRES, SQLITE, uri -> shop(p ->
                        read(p).then(p.sinkDb("Load", SinkDb.options().table("t").uri(uri).upsert("id")
                                .dedupPolicy(DedupPolicy.FIRST))))),
                text("a dedup policy SQLite does not know in a migrate", STATEMENTS, POSTGRES, SQLITE,
                        uri -> shop(p -> p.migrate("Copy", Migrate.options().sourceUri("mysql://oltp/shop")
                                .query("SELECT 1").table("t").targetUri(uri).upsert("id")
                                .dedupPolicy(DedupPolicy.FAIL)))),
                partSize("below the least", 5, 4),
                partSize("above the most", 1024, 1025));
    }

    private static RefusalCase partSize(String name, int good, int bad) {
        IntFunction<Pipeline> archive = size -> shop(p -> read(p).then(p.sinkFile("Archive",
                SinkFile.options().path("events.csv").connId("exports-s3").partSizeMb(size))));
        return new RefusalCase("a part size " + name, PARTS, () -> archive.apply(good),
                ir -> config(ir, "archive_1").put("part_size_mb", bad), () -> archive.apply(bad));
    }

    private static Stream<RefusalCase> partitions() {
        MigratePartition byId = MigratePartition.numeric("id", 1L, 100L);
        UnaryOperator<Migrate> upsert = options -> options.upsert("id");
        return Stream.of(
                text("a partition on a column that is no simple name", "order_id", "order id",
                        column -> partitioned(MigratePartition.numeric(column, 1L, 100L),
                                options -> options.upsert(column))),
                changed("a partition with one boundary", () -> partitioned(byId, upsert),
                        ir -> partition(ir).putArray("boundaries").add(1),
                        () -> partitioned(MigratePartition.numeric("id", 1L), upsert)),
                changed("a partition whose boundaries do not increase", () -> partitioned(byId, upsert),
                        ir -> partition(ir).putArray("boundaries").add(1).add(1),
                        () -> partitioned(MigratePartition.numeric("id", 1L, 1L), upsert)),
                changed("a partition that copies no range at once", () -> partitioned(byId.maxParallel(1), upsert),
                        ir -> partition(ir).put("max_parallel", 0),
                        () -> partitioned(byId.maxParallel(0), upsert)),
                changed("a partition that copies over 64 ranges at once",
                        () -> partitioned(byId.maxParallel(64), upsert),
                        ir -> partition(ir).put("max_parallel", 65),
                        () -> partitioned(byId.maxParallel(65), upsert)),
                text("a date partition with a boundary that is no timestamp", "2026-01-01T00:00:00Z", "2026-01-01",
                        first -> partitioned(MigratePartition.date("id", first, "2026-02-01T00:00:00Z"), upsert)),
                changed("a partitioned copy that appends", () -> partitioned(byId, upsert),
                        ir -> config(ir, "copy_1").put("mode", "append").remove("key_columns"),
                        () -> partitioned(byId, options -> options.mode(WriteMode.APPEND))),
                changed("a partitioned copy whose keys leave the partition column out",
                        () -> partitioned(byId, upsert),
                        ir -> config(ir, "copy_1").putArray("key_columns").add("other"),
                        () -> partitioned(byId, options -> options.upsert("other"))),
                changed("a partitioned copy that creates its table",
                        () -> partitioned(byId, options -> options.upsert("id").createTable(false)),
                        ir -> config(ir, "copy_1").put("create_table", true),
                        () -> partitioned(byId, options -> options.upsert("id").createTable(true))));
    }

    private static Stream<RefusalCase> changes() {
        MigratePartition byId = MigratePartition.numeric("id", 1L, 100L);
        return Stream.of(
                changed("a copy with a cursor column that appends",
                        () -> shop(p -> migrate(p, Migrate.options().upsert("id").cursorColumn("updated_at"))),
                        ir -> config(ir, "copy_1").put("mode", "append").remove("key_columns"),
                        () -> shop(p -> migrate(p, Migrate.options().cursorColumn("updated_at")))),
                text("a cursor column that is no simple name", "updated_at", "o.updated_at",
                        column -> shop(p -> migrate(p, Migrate.options().upsert("id").cursorColumn(column)))),
                changed("a partitioned copy with a cursor column",
                        () -> partitioned(byId, options -> options.upsert("id")),
                        ir -> config(ir, "copy_1").put("incremental", true).put("cursor_column", "id"),
                        () -> partitioned(byId, options -> options.upsert("id").cursorColumn("id"))),
                changed("a partitioned cdc",
                        () -> partitioned(byId, options -> options.upsert("id")),
                        ir -> config(ir, "copy_1").put("cdc", true).put("source_table", "public.orders"),
                        () -> partitioned(byId, options -> options.upsert("id").cdc("public.orders", "id"))),
                changed("a partitioned copy with a delete policy",
                        () -> partitioned(byId, options -> options.upsert("id")),
                        ir -> config(ir, "copy_1").put("delete_policy", "soft_delete"),
                        () -> partitioned(byId, options -> options.upsert("id")
                                .deletePolicy(DeletePolicy.SOFT_DELETE))));
    }

    private static ObjectNode partition(ObjectNode ir) {
        return (ObjectNode) config(ir, "copy_1").path("partition");
    }

    private static Pipeline partitioned(MigratePartition partition, UnaryOperator<Migrate> options) {
        return shop(p -> migrate(p, options.apply(Migrate.options()).partition(partition)));
    }

    private static Stream<RefusalCase> waits() {
        return Stream.of(
                waiting("a wait for a file with no path", "/in/ready", "", Wait::fileExists),
                waiting("a wait for a url with no url", API, "", Wait::http),
                waiting("a wait for a pipeline with no id", "nightly", "", Wait::pipeline),
                waiting("a wait that polls every 0s", "30s", "0s",
                        poll -> Wait.fileExists("/in/ready").pollInterval(poll)),
                waiting("a wait that polls at no Go duration", "30s", "often",
                        poll -> Wait.fileExists("/in/ready").pollInterval(poll)),
                waiting("a wait that times out after 0s", "1h", "0s",
                        timeout -> Wait.fileExists("/in/ready").timeout(timeout)),
                waiting("a wait that times out at no Go duration", "1h", "later",
                        timeout -> Wait.fileExists("/in/ready").timeout(timeout)),
                waiting("a wait whose offset is no Go duration", "1h", "later",
                        offset -> Wait.intervalElapsed().offset(offset)));
    }

    private static RefusalCase waiting(String name, String good, String bad, Function<String, Wait> options) {
        return text(name, WAIT, good, bad, value -> shop(p -> p.wait("Ready", read(p), options.apply(value))));
    }

    private static Stream<RefusalCase> paginations() {
        return Stream.of(
                new RefusalCase("an offset pagination with no page size", PAGINATE,
                        () -> fetched(Pagination.offset(100)),
                        ir -> ((ObjectNode) config(ir, "fetch_1").path("pagination")).put("page_size", 0),
                        () -> fetched(Pagination.offset(0))),
                text("a cursor pagination with no cursor path", PAGINATE, "meta.next", "",
                        path -> fetched(Pagination.cursor(path, "cursor"))),
                text("a cursor pagination with no cursor param", PAGINATE, "after", "",
                        param -> fetched(Pagination.cursor("meta.next", param))),
                text("a next link pagination with no path", PAGINATE, "links.next", "",
                        path -> fetched(Pagination.nextLink(path))));
    }

    private static Pipeline fetched(Pagination pagination) {
        return fetched(SourceApi.options().url(API).pagination(pagination));
    }

    private static Stream<RefusalCase> profiles() {
        SourceApi strict = SourceApi.options().url(API).profile(ExecutionProfile.strict());
        ExecutionProfile safe = ExecutionProfile.publicApiSafe();
        return Stream.of(
                changed("a strict profile with no pagination",
                        () -> fetched(strict.pagination(Pagination.offset(100))),
                        ir -> config(ir, "fetch_1").remove("pagination"),
                        () -> fetched(strict)),
                strictWith("cursor", Pagination.cursor("meta.next", "after")),
                strictWith("next_link", Pagination.nextLink("links.next")),
                strictWith("link_header", Pagination.linkHeader()),
                changed("a mapped source_api with a profile", () -> perCustomer(api -> api),
                        ir -> config(ir, "fetch_1").setAll(written(SourceApi.options().url(API).profile(safe))),
                        () -> perCustomer(api -> api.profile(safe))));
    }

    private static RefusalCase strictWith(String strategy, Pagination pagination) {
        SourceApi paged = SourceApi.options().url(API).pagination(pagination);
        ExecutionProfile strict = ExecutionProfile.strict();
        return new RefusalCase("a strict profile with a " + strategy + " pagination and 2 requests at once", FETCH,
                () -> fetched(paged.profile(strict)),
                ir -> ((ObjectNode) config(ir, "fetch_1").path("execution")).put("max_concurrency", 2),
                () -> fetched(paged.profile(strict.maxConcurrency(2))));
    }

    private static ObjectNode written(SourceApi options) {
        return config(JSON.readTree(fetched(options).toJson()), "fetch_1");
    }

    private static Pipeline fetched(SourceApi options) {
        return shop(p -> p.sourceApi("Fetch", options));
    }

    private static Stream<RefusalCase> dependencies() {
        return Stream.of(
                rule("whenPaused on a gate", Dependency.trigger("stock").whenPaused(true),
                        rule -> rule.put("mode", "gate"), () -> Dependency.gate("stock").whenPaused(true)),
                rule("a dependency with a negative time limit", Dependency.gate("stock").within(Duration.ofHours(1)),
                        rule -> rule.put("within_seconds", -1),
                        () -> Dependency.gate("stock").within(Duration.ofSeconds(-1))),
                rule("a dependency with a time limit of more than 36500 days",
                        Dependency.gate("stock").within(Duration.ofDays(36_500)),
                        rule -> rule.put("within_seconds", Duration.ofDays(36_500).toSeconds() + 1),
                        () -> Dependency.gate("stock").within(Duration.ofDays(36_500).plusSeconds(1))),
                rule("a dependency with no pipeline", Dependency.trigger("stock"),
                        rule -> rule.put("pipeline_id", ""), () -> Dependency.trigger("")),
                rule("a pipeline that starts itself", Dependency.trigger("stock"),
                        rule -> rule.put("pipeline_id", "shop"), () -> Dependency.trigger("shop")),
                new RefusalCase("a pipeline that waits for itself", SAVE,
                        () -> dependent(builder -> builder.dependsOn("stock")),
                        ir -> ir.putArray("depends_on").add("shop"),
                        () -> dependent(builder -> builder.dependsOn("shop"))));
    }

    private static RefusalCase rule(String name, Dependency accepted, Consumer<ObjectNode> change,
            Supplier<Dependency> refused) {
        return new RefusalCase(name, SAVE, () -> dependent(builder -> builder.dependsOn(accepted)),
                ir -> change.accept((ObjectNode) ir.path("dependency_rules").get(0)),
                () -> dependent(builder -> builder.dependsOn(refused.get())));
    }

    private static Pipeline dependent(UnaryOperator<Pipeline.Builder> dependencies) {
        Pipeline p = dependencies.apply(Pipeline.builder("Shop")).build();
        read(p);
        return p;
    }

    private static Stream<RefusalCase> plugins() {
        Plugin events = Plugin.source("source_acme", "events");
        Plugin clean = Plugin.transform("acme_clean");
        return Stream.of(
                edge("an edge into a source of a plugin",
                        () -> shop(p -> {
                            read(p).then(log(p));
                            p.plugin("Events", events).then(p.plugin("Clean", clean));
                        }),
                        "read_1", "events_1",
                        () -> shop(p -> read(p).then(p.plugin("Events", events)))),
                changed("a pipeline that starts with a transform of a plugin",
                        () -> shop(p -> p.plugin("Clean", p.plugin("Events", events), clean)),
                        ir -> {
                            ((ArrayNode) ir.path("nodes")).remove(0);
                            ir.putArray("edges");
                        },
                        () -> shop(p -> p.plugin("Clean", clean))));
    }

    private static Pipeline shop(Consumer<Pipeline> nodes) {
        Pipeline p = Pipeline.builder("Shop").build();
        nodes.accept(p);
        return p;
    }

    private static DatasetRef read(Pipeline p) {
        return p.sourceFile("Read", SourceFile.options().path("/in/orders.csv"));
    }

    private static DatasetRef orders(Pipeline p) {
        return p.sourceDb("Orders", SourceDb.options().query("SELECT 1").connId("shop"));
    }

    private static DatasetRef customers(Pipeline p) {
        return customers(p, "Customers");
    }

    private static DatasetRef customers(Pipeline p, String name) {
        return p.sourceDb(name, SourceDb.options().query("SELECT id FROM customers").connId("shop"));
    }

    private static NodeRef log(Pipeline p) {
        return p.sinkFile("Log", SinkFile.options().path("/out/log.csv"));
    }

    private static DatasetRef migrate(Pipeline p, Migrate options) {
        return p.migrate("Copy", options.sourceConnId("oltp").query("SELECT 1").targetConnId("dwh").table("t"));
    }

    private static Code script() {
        return Code.python("output_data = rows");
    }
}
