package dev.brokoli.pipeline;

import dev.brokoli.bundle.TaskBundle;
import dev.brokoli.bundle.TaskBundles;
import dev.brokoli.bundle.internal.CanonicalJson;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import tools.jackson.databind.node.ArrayNode;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * A pipeline being built, which compiles to Brokoli's pipeline IR. Each node is added by the method named after
 * its type, which returns the node; {@link NodeRef#then(NodeRef)} or a node's {@code input} draws the edges:
 *
 * <pre>{@code
 * Pipeline p = Pipeline.builder("Sales ETL").pipelineId("sales-etl").build();
 * DatasetRef rows = p.sourceFile("Read", SourceFile.options().path("/data/sales.csv"));
 * DatasetRef clean = rows.then(p.transform("Clean", Transform.options().rules(List.of(
 *         Map.of("type", "filter", "condition", "amount > 0")))));
 * clean.then(p.sinkFile("Write", SinkFile.options().path("/data/out.csv")));
 * String digest = p.digest();
 * }</pre>
 *
 * <p>An edge the server refuses is refused when it is drawn: one out of a sink, a notify or a migrate, and one into
 * a node that reads no other node's output: a source, a dbt or a migrate, unless the node runs once per item of
 * the node the edge comes from, as {@link NodeMap} says, and one between a node of a {@link Group} and a node outside
 * it.
 *
 * <p>The same pipeline gives the same IR, rendering and digest as the Python SDK does: a node's id is made from
 * its name, {@link #render()} is the canonical rendering of core's {@code ir-canonicalization.md}, and
 * {@link #digest()} its {@code sha256:} digest. A pipeline is not safe to build from several threads at once.
 */
public final class Pipeline {

    private static final String IR_VERSION = "2.0";
    private static final String CONDITIONAL_ROUTING_IR_VERSION = "2.1";
    private static final String TASK_INTERFACE_IR_VERSION = "2.2";
    private static final String MAPPED_GROUPS_IR_VERSION = "2.3";
    private static final Set<String> ADDED_BEFORE_THEIR_ONE_INPUT = Set.of(IrFields.CONTRACT_GATE, IrFields.CONDITION);
    private static final List<String> CONTRACT_KEYS = List.of(IrFields.IR_VERSION, IrFields.CONTRACT,
            IrFields.INPUT, IrFields.RULES);
    private static final String SEPARATOR = "_";
    private static final List<String> HOOK_EVENTS = List.of(IrFields.ON_START, IrFields.ON_SUCCESS,
            IrFields.ON_FAILURE, IrFields.ON_NODE_FAILURE);
    private static final Set<String> NEED_NO_EDGE = Set.of(IrFields.MIGRATE, IrFields.CALL, IrFields.BASH,
            IrFields.DBT);

    private static final JsonNodeFactory JSON = JsonNodeFactory.instance;
    private static final JsonMapper WRITER = JsonMapper.builder().build();

    private final String name;
    private final String pipelineId;
    private final String description;
    private final String schedule;
    private final String scheduleTimezone;
    private final boolean catchUp;
    private final Overlap overlap;
    private final String slaDeadline;
    private final String slaTimezone;
    private final List<String> tags;
    private final List<String> dependsOn;
    private final List<Dependency> dependencyRules;
    private final Map<String, String> params;
    private final boolean enabled;
    private final boolean webhook;
    private final Map<String, Hook> hooks;
    private final TaskProject project;
    private final Map<String, Node> nodes = new LinkedHashMap<>();
    private final List<Edge> edges = new ArrayList<>();
    private final Map<String, Integer> counters = new HashMap<>();
    private final Map<String, JsonNode> parameters = new LinkedHashMap<>();
    private final Map<String, TaskBundle> bundles = new LinkedHashMap<>();
    private final Map<String, DatasetSchema> schemas = new HashMap<>();
    private final Map<String, String> conditions = new HashMap<>();
    private final Map<String, String> enclosingGroups = new HashMap<>();
    private final Map<String, Collect> collects = new HashMap<>();
    private final Deque<String> openGroups = new ArrayDeque<>();
    private List<TaskBundle> packaged;

    private Pipeline(Builder builder) {
        this.name = builder.name;
        this.pipelineId = builder.pipelineId.isEmpty() ? NodeIds.pipelineId(builder.name) : builder.pipelineId;
        this.description = builder.description;
        this.schedule = builder.schedule;
        this.scheduleTimezone = builder.scheduleTimezone;
        this.catchUp = builder.catchUp;
        this.overlap = builder.overlap;
        this.slaDeadline = builder.slaDeadline;
        this.slaTimezone = builder.slaTimezone;
        this.tags = builder.tags;
        this.dependsOn = List.copyOf(builder.dependsOn);
        this.dependencyRules = List.copyOf(builder.dependencyRules);
        this.params = builder.params;
        this.enabled = builder.enabled;
        this.webhook = builder.webhook;
        this.hooks = new LinkedHashMap<>();
        HOOK_EVENTS.stream()
                .filter(builder.hooks::containsKey)
                .forEach(event -> hooks.put(event, builder.hooks.get(event)));
        this.project = builder.project;
    }

    /**
     * Starts a pipeline.
     *
     * @param name the pipeline's name, such as {@code "Sales ETL"}
     * @return a builder for the pipeline's settings
     * @throws NullPointerException if the name is {@code null}
     */
    public static Builder builder(String name) {
        return new Builder(name);
    }

    /**
     * Adds a {@code source_file} node, which reads a file.
     *
     * @param name the node's name, such as {@code "Read"}
     * @param options the file to read, its format, what happens to it after the run and the node's options
     * @return the node
     * @throws PipelineException if the options pick a file and the path ends in a slash or has a wildcard in a
     *         directory, or the file moves to the directory it is read from or moves in a group, which the server
     *         refuses, or the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef sourceFile(String name, SourceFile options) {
        Objects.requireNonNull(name, "name");
        SourceFileRules.requireReadable(name, options, Optional.ofNullable(openGroups.peek()));
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.PATH, options.path());
        config.put(IrFields.FORMAT, options.format());
        writeSchema(config, options.schema());
        options.connId().ifPresent(connId -> config.put(IrFields.CONN_ID, connId));
        options.pick().ifPresent(pick -> config.put(IrFields.PICK, pick.irValue()));
        options.afterRead().ifPresent(afterRead -> config.putObject(IrFields.AFTER_READ)
                .put(IrFields.MOVE_TO, afterRead.moveTo()));
        options.node().writeRetriesAndTimeout(config);
        options.node().writePool(config);
        return dataset(add(IrFields.SOURCE_FILE, name, config, null, List.of(), options.node()), options.schema());
    }

    /**
     * Adds a {@code transform} node with no input yet; {@link NodeRef#then(NodeRef)} gives it one.
     *
     * @param name the node's name, such as {@code "Clean"}
     * @param options the node's rules and options
     * @return the node
     * @throws PipelineException if a rule has a value with no JSON form, a {@code rename} rule has no mapping, or
     *         the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef transform(String name, Transform options) {
        return transform(name, List.of(), options);
    }

    /**
     * Adds a {@code transform} node that reads another node's output.
     *
     * @param name the node's name, such as {@code "Clean"}
     * @param input the node whose output it reads
     * @param options the node's rules and options
     * @return the node
     * @throws PipelineException if the input belongs to another pipeline, is a condition that routes branches, or is a
     *         sink, a notify or a migrate, which the server refuses an edge from, a rule has a value with no JSON form,
     *         a {@code rename} rule has no mapping, or the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef transform(String name, NodeRef input, Transform options) {
        return transform(name, List.of(input), options);
    }

    /**
     * Adds a {@code sink_file} node with no input yet; {@link NodeRef#then(NodeRef)} gives it one, and so does a map.
     *
     * @param name the node's name, such as {@code "Write"}
     * @param options the file to write, its format, the map and the node's options
     * @return the node
     * @throws PipelineException if an option has an {@code ${item...}} reference and the options have no map; the
     *         options have a map and the path has no such reference, or another option has one, which the server
     *         refuses, or the map zips collections, or its collection belongs to another pipeline, is a condition that
     *         routes branches, or is a sink, a notify or a migrate, which the server refuses an edge from; or the node
     *         key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef sinkFile(String name, SinkFile options) {
        return sinkFile(name, List.of(), options);
    }

    /**
     * Adds a {@code sink_file} node that writes another node's output.
     *
     * @param name the node's name, such as {@code "Write"}
     * @param input the node whose output it writes
     * @param options the file to write, its format, the map and the node's options
     * @return the node
     * @throws PipelineException as {@link #sinkFile(String, SinkFile)} throws it; if the input belongs to another
     *         pipeline, is a condition that routes branches, or is a sink, a notify or a migrate, which the server
     *         refuses an edge from; or if the options have a map over another node than the input, whose rows the
     *         server would not write
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef sinkFile(String name, NodeRef input, SinkFile options) {
        return sinkFile(name, List.of(input), options);
    }

    /**
     * Adds a {@code bash} node with no input yet; {@link NodeRef#then(NodeRef)} gives it one.
     *
     * @param name the node's name, such as {@code "Refresh"}
     * @param options the command, its environment and limits, and the node's options
     * @return the node
     * @throws PipelineException if the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef bash(String name, Bash options) {
        return bash(name, List.of(), options);
    }

    /**
     * Adds a {@code bash} node that runs after another node and passes that node's output through.
     *
     * @param name the node's name, such as {@code "Refresh"}
     * @param input the node it runs after
     * @param options the command, its environment and limits, and the node's options
     * @return the node
     * @throws PipelineException if the input belongs to another pipeline, is a condition that routes branches, or is a
     *         sink, a notify or a migrate, which the server refuses an edge from, or the node key is the id of another
     *         node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef bash(String name, NodeRef input, Bash options) {
        return bash(name, List.of(input), options);
    }

    /**
     * Adds a {@code source_db} node, which reads the rows a query returns. With a map, it runs the query once per
     * item, and the query reads the item's columns as {@code ${item.id}}.
     *
     * @param name the node's name, such as {@code "Orders"}
     * @param options the query, the database it runs on, the map and the node's options
     * @return the node
     * @throws PipelineException if the query has an {@code ${item...}} reference and the options have no map, which
     *         the server refuses, the query has a reference where {@link SourceDb#query(String)} says none can be, a
     *         map's collection belongs to another pipeline, is a condition that routes branches, or is a sink, a
     *         notify or a migrate, which the server refuses an edge from, or the node key is the id of another node
     *         of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef sourceDb(String name, SourceDb options) {
        Objects.requireNonNull(name, "name");
        MapRules.requireQueryMapped(name, options.query(), options.map());
        SqlReferences.requireBindable(IrFields.SOURCE_DB + " " + name, options.query());
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.QUERY, options.query());
        options.connId().ifPresent(connId -> config.put(IrFields.CONN_ID, connId));
        options.uri().ifPresent(uri -> config.put(IrFields.URI, uri));
        writeSchema(config, options.schema());
        options.node().writeRetriesAndTimeout(config);
        options.node().writePool(config);
        config.put(IrFields.SCHEMA_HINT, IrFields.QUERY_RESULT);
        List<NodeRef> collections = MapRules.withCollections(List.of(), config, options.map());
        return dataset(add(IrFields.SOURCE_DB, name, config, null, collections, options.node()), options.schema());
    }

    /**
     * Adds a {@code join} node that joins two nodes' outputs. The edge from the left input is drawn first. When
     * both inputs declare a schema, or are joins that wrote one, the join writes the schema of its output as the
     * Python SDK derives it: the left columns, then the right columns named by the collision policy, without the
     * right key when both keys have the same name. It is closed when both inputs' schemas are closed, and
     * {@link AdditionalColumns#UNKNOWN} otherwise.
     *
     * @param name the node's name, such as {@code "Enrich"}
     * @param left the node whose output is the left side
     * @param right the node whose output is the right side
     * @param options the key columns, the join type, the collision policy and the node's options
     * @return the node
     * @throws PipelineException if an input belongs to another pipeline, is a condition that routes branches, or is a
     *         sink, a notify or a migrate, which the server refuses an edge from, both inputs are the same node, which
     *         core refuses, the node key is the id of another node of the pipeline, or both inputs declare a schema and
     *         a key is not a column of its side's schema, the keys' declared types differ with neither being
     *         {@code unknown}, the error collision policy meets a right column the left input has too, or a right
     *         column's name in the output is already taken
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef join(String name, NodeRef left, NodeRef right, Join options) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(left, "left");
        Objects.requireNonNull(right, "right");
        requireOwn(left);
        requireOwn(right);
        if (left.isSameOutputAs(right)) {
            throw new PipelineException("join " + name + " reads only " + left.nodeId() + "; core runs a join of"
                    + " exactly two different inputs, so give one side its own node that reads the same rows");
        }
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.JOIN_TYPE, options.type().irValue());
        config.put(IrFields.LEFT_KEY, options.leftKey());
        config.put(IrFields.RIGHT_KEY, options.rightKey());
        config.put(IrFields.COLLISION_POLICY, options.collisionPolicy().irValue());
        options.rightAlias().ifPresent(alias -> config.put(IrFields.RIGHT_ALIAS, alias));
        options.node().writeRetriesAndTimeout(config);
        Optional<DatasetSchema> schema = joinSchema(name, left, right, options);
        writeSchema(config, schema);
        return dataset(add(IrFields.JOIN, name, config, null, List.of(left, right), options.node()), schema);
    }

    /**
     * Adds a {@code quality_check} node with no input yet; {@link NodeRef#then(NodeRef)} gives it one.
     *
     * @param name the node's name, such as {@code "Gate"}
     * @param options the node's rules and options
     * @return the node
     * @throws PipelineException if a rule has a value with no JSON form, or the node key is the id of another node
     *         of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef qualityCheck(String name, QualityCheck options) {
        return qualityCheck(name, List.of(), options);
    }

    /**
     * Adds a {@code quality_check} node that checks another node's output.
     *
     * @param name the node's name, such as {@code "Gate"}
     * @param input the node whose output it checks
     * @param options the node's rules and options
     * @return the node
     * @throws PipelineException if the input belongs to another pipeline, is a condition that routes branches, or is a
     *         sink, a notify or a migrate, which the server refuses an edge from, a rule has a value with no JSON form,
     *         or the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef qualityCheck(String name, NodeRef input, QualityCheck options) {
        return qualityCheck(name, List.of(input), options);
    }

    /**
     * Adds a {@code sink_db} node with no input yet; {@link NodeRef#then(NodeRef)} gives it one, and so does a map.
     *
     * @param name the node's name, such as {@code "Load"}
     * @param options the table, how it is written, the database, the map and the node's options
     * @return the node
     * @throws PipelineException if the URI is of a ClickHouse database and the mode is an upsert, which ClickHouse does
     *         not have; the URI is of a SQLite database and an upsert has another dedup policy than
     *         {@link DedupPolicy#LATEST}, which SQLite does not know; an option has an {@code ${item...}} reference,
     *         which a {@code sink_db} does not take; the options have a map and are not an upsert, or create or
     *         truncate the table, which the server refuses, or the map zips collections, or its collection belongs to
     *         another pipeline, is a condition that routes branches, or is a sink, a notify or a migrate, which the
     *         server refuses an edge from; or the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef sinkDb(String name, SinkDb options) {
        return sinkDb(name, List.of(), options);
    }

    /**
     * Adds a {@code sink_db} node that writes another node's output.
     *
     * @param name the node's name, such as {@code "Load"}
     * @param input the node whose output it writes
     * @param options the table, how it is written, the database, the map and the node's options
     * @return the node
     * @throws PipelineException as {@link #sinkDb(String, SinkDb)} throws it; if the input belongs to another
     *         pipeline, is a condition that routes branches, or is a sink, a notify or a migrate, which the server
     *         refuses an edge from; or if the options have a map over another node than the input, whose rows the
     *         server would not write
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef sinkDb(String name, NodeRef input, SinkDb options) {
        return sinkDb(name, List.of(input), options);
    }

    /**
     * Adds a {@code source_api} node, which reads the records an HTTP endpoint returns.
     *
     * @param name the node's name, such as {@code "Fetch"}
     * @param options the request, where the records are in the body, the pagination, the map and the node's
     *        options; with a map, the request is made once per item, and reads the item's columns as
     *        {@code ${item.id}}
     * @return the node
     * @throws PipelineException if the body has a value with no JSON form, the request has an {@code ${item...}}
     *         reference and the options have no map, the options have a map and the request has an
     *         {@code ${item...}} reference anywhere but the path or query of a full URL, a header or parameter value
     *         or a value of a JSON body, or the pagination checkpoints, or paces its requests while the map runs
     *         more than one item at once, which the server refuses, the options have a map and a profile, which
     *         checkpoints, the profile is {@link ExecutionProfile#strict()} and has either no
     *         pagination, or more than one request at once with a {@code cursor}, a {@code next_link} or a
     *         {@code link_header} one,
     *         a map's collection belongs to another pipeline, is a condition that routes branches, or is a sink, a
     *         notify or a migrate, which the server refuses an edge from, or the node key is the id of another
     *         node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef sourceApi(String name, SourceApi options) {
        ObjectNode config = request(name, IrFields.DATASET, options);
        options.records().ifPresent(records -> config.put(IrFields.RECORDS, records));
        writeSchema(config, options.schema());
        options.profile().ifPresent(profile -> writeProfile(config, profile));
        writeFetch(config, options);
        options.pagination().ifPresent(pagination -> writePagination(config, pagination));
        config.put(IrFields.SCHEMA_HINT, IrFields.API_RESPONSE);
        MapRules.requireRequestMapped(name, config, options.map());
        ProfileRules.requireAllowed(name, options);
        MapRules.requireMappableExecution(name, options.map(), options.pagination());
        List<NodeRef> collections = MapRules.withCollections(List.of(), config, options.map());
        return dataset(add(IrFields.SOURCE_API, name, config, null, collections, options.node()), options.schema());
    }

    /**
     * Adds a {@code source_api} node, which reads one value from the body an HTTP endpoint returns. Its output has one
     * row and one column, {@code value}.
     *
     * @param name the node's name, such as {@code "Count"}
     * @param options the path to the value, the request, the map and the node's options, such as
     *        {@code SourceApi.scalar("meta.total").url("https://api.example.com/items")}; with a map, the request is
     *        made once per item, and reads the item's columns as {@code ${item.id}}
     * @return the node
     * @throws PipelineException if the body has a value with no JSON form, the options have an {@code ${item...}}
     *         reference and no map, the options have a map and an {@code ${item...}} reference anywhere but the path or
     *         query of a full URL, a header or parameter value or a value of a JSON body, a map's collection belongs
     *         to another pipeline, is a condition that routes branches, or is a sink, a notify or a migrate, which the
     *         server refuses an edge from, or the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef sourceApi(String name, SourceApiScalar options) {
        ObjectNode config = request(name, IrFields.SCALAR, options);
        options.valuePath().ifPresent(valuePath -> config.put(IrFields.VALUE_PATH, valuePath));
        writeFetch(config, options);
        config.put(IrFields.SCHEMA_HINT, IrFields.API_RESPONSE);
        MapRules.requireRequestMapped(name, config, options.map());
        List<NodeRef> collections = MapRules.withCollections(List.of(), config, options.map());
        return new NodeRef(add(IrFields.SOURCE_API, name, config, null, collections, options.node()), this);
    }

    /**
     * Adds a {@code source_api} node, which stores the body an HTTP endpoint returns as a file. Its output has one row
     * that says where the file is and what it is, in the columns {@code uri}, {@code media_type}, {@code size_bytes}
     * and {@code checksum}.
     *
     * @param name the node's name, such as {@code "Logo"}
     * @param options the request and the node's options, such as
     *        {@code SourceApi.artifact().url("https://example.com/logo.png")}
     * @return the node
     * @throws PipelineException if the body has a value with no JSON form, the options have an {@code ${item...}}
     *         reference, which only a node that runs once per item can fill, or the node key is the id of another node
     *         of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef sourceApi(String name, SourceApiArtifact options) {
        ObjectNode config = request(name, IrFields.ARTIFACT, options);
        writeFetch(config, options);
        config.put(IrFields.SCHEMA_HINT, IrFields.API_RESPONSE);
        MapRules.requireArtifactRunsOnce(name, config);
        return new NodeRef(add(IrFields.SOURCE_API, name, config, null, List.of(), options.node()), this);
    }

    /**
     * Adds a {@code sink_api} node with no input yet; {@link NodeRef#then(NodeRef)} gives it one, and so does a map.
     *
     * @param name the node's name, such as {@code "Push"}
     * @param options the endpoint, how the rows are sent, the map and the node's options
     * @return the node
     * @throws PipelineException if the body has a value with no JSON form, or no value {@code "{{rows}}"}, which the
     *         server refuses; an option has an {@code ${item...}} reference and the options have no map; the options
     *         have a map and such a reference anywhere but the path or query of a full URL, a header value or a value
     *         of the body, which the server refuses, or the map zips collections, or its collection belongs to another
     *         pipeline, is a condition that routes branches, or is a sink, a notify or a migrate, which the server
     *         refuses an edge from; or the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef sinkApi(String name, SinkApi options) {
        return sinkApi(name, List.of(), options);
    }

    /**
     * Adds a {@code sink_api} node that sends another node's output.
     *
     * @param name the node's name, such as {@code "Push"}
     * @param input the node whose output it sends
     * @param options the endpoint, how the rows are sent, the map and the node's options
     * @return the node
     * @throws PipelineException as {@link #sinkApi(String, SinkApi)} throws it; if the input belongs to another
     *         pipeline, is a condition that routes branches, or is a sink, a notify or a migrate, which the server
     *         refuses an edge from; or if the options have a map over another node than the input, whose rows the
     *         server would not write
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef sinkApi(String name, NodeRef input, SinkApi options) {
        return sinkApi(name, List.of(input), options);
    }

    /**
     * Adds a {@code code} node with no input yet; {@link NodeRef#then(NodeRef)} gives it one.
     *
     * @param name the node's name, such as {@code "Enrich"}
     * @param options the script, its runtime and limits, the map and the node's options
     * @return the node
     * @throws PipelineException if a map's collection belongs to another pipeline, is a condition that routes
     *         branches, or is a sink, a notify or a migrate, which the server refuses an edge from, or the node key
     *         is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef code(String name, Code options) {
        return code(name, List.of(), options);
    }

    /**
     * Adds a {@code code} node that runs its script on another node's output.
     *
     * @param name the node's name, such as {@code "Enrich"}
     * @param input the node whose output the script reads
     * @param options the script, its runtime and limits, the map and the node's options
     * @return the node
     * @throws PipelineException if the input or a map's collection belongs to another pipeline, is a condition that
     *         routes branches, or is a sink, a notify or a migrate, which the server refuses an edge from, or the
     *         node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef code(String name, NodeRef input, Code options) {
        return code(name, List.of(input), options);
    }

    /**
     * Adds a {@code notify} node with no input yet; {@link NodeRef#then(NodeRef)} gives it one.
     *
     * @param name the node's name, such as {@code "Alert"}
     * @param options where the message goes, the message and the node's options
     * @return the node
     * @throws PipelineException if the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef notify(String name, Notify options) {
        return notify(name, List.of(), options);
    }

    /**
     * Adds a {@code notify} node that runs after another node and passes that node's output through.
     *
     * @param name the node's name, such as {@code "Alert"}
     * @param input the node it runs after, whose row count the message can name
     * @param options where the message goes, the message and the node's options
     * @return the node
     * @throws PipelineException if the input belongs to another pipeline, is a condition that routes branches, or is a
     *         sink, a notify or a migrate, which the server refuses an edge from, or the node key is the id of another
     *         node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef notify(String name, NodeRef input, Notify options) {
        return notify(name, List.of(input), options);
    }

    /**
     * Adds a {@code condition} node with no input yet; {@link NodeRef#then(NodeRef)} gives it one, and
     * {@link ConditionRef#when(NodeRef)} and {@link ConditionRef#otherwise(NodeRef)} draw its branches. It takes
     * exactly one input, and {@link #validate()} reports a node outside every group that has none. In a {@link Group}
     * the condition that no edge leads to is the group's first node: its input is the item.
     *
     * @param name the node's name, such as {@code "Any Rows"}
     * @param options the expression and the node key
     * @return the node
     * @throws PipelineException if the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public ConditionRef conditionNode(String name, Condition options) {
        return conditionNode(name, List.of(), options);
    }

    /**
     * Adds a {@code condition} node that routes another node's output; {@link ConditionRef#when(NodeRef)} and
     * {@link ConditionRef#otherwise(NodeRef)} draw its branches.
     *
     * @param name the node's name, such as {@code "Any Rows"}
     * @param input the node whose output it routes
     * @param options the expression and the node key
     * @return the node
     * @throws PipelineException if the input belongs to another pipeline, is a condition that routes branches, or is a
     *         sink, a notify or a migrate, which the server refuses an edge from, a condition that routes branches is
     *         upstream of the input, or the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public ConditionRef conditionNode(String name, NodeRef input, Condition options) {
        return conditionNode(name, List.of(input), options);
    }

    /**
     * Adds a {@code union} node that appends the rows of two or more nodes' outputs into one dataset, with an edge
     * from each input in order.
     *
     * @param name the node's name, such as {@code "Merge"}
     * @param first the first input
     * @param second the second input
     * @param more the other inputs, if any
     * @return the node
     * @throws PipelineException if an input belongs to another pipeline, is a condition that routes branches, or is a
     *         sink, a notify or a migrate, which the server refuses an edge from, or the inputs are fewer than two
     *         different nodes, which core refuses
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef union(String name, NodeRef first, NodeRef second, NodeRef... more) {
        return union(name, Union.options(), first, second, more);
    }

    /**
     * Adds a {@code union} node with a node key that appends the rows of two or more nodes' outputs into one
     * dataset, with an edge from each input in order.
     *
     * @param name the node's name, such as {@code "Merge"}
     * @param options the node key
     * @param first the first input
     * @param second the second input
     * @param more the other inputs, if any
     * @return the node
     * @throws PipelineException if an input belongs to another pipeline, is a condition that routes branches, or is a
     *         sink, a notify or a migrate, which the server refuses an edge from, the inputs are fewer than two
     *         different nodes, which core refuses, or the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef union(String name, Union options, NodeRef first, NodeRef second, NodeRef... more) {
        Objects.requireNonNull(name, "name");
        List<NodeRef> inputs = new ArrayList<>(List.of(first, second));
        inputs.addAll(List.of(more));
        inputs.forEach(this::requireOwn);
        if (inputs.stream().allMatch(first::isSameOutputAs)) {
            throw new PipelineException("union " + name + " reads only " + first.nodeId() + "; core runs a union of"
                    + " at least two different inputs");
        }
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.MODE, IrFields.UNION);
        return new DatasetRef(add(IrFields.UNION, name, config, null, inputs, options.node()), this);
    }

    /**
     * Adds a {@code wait} node with no input yet, which parks the run until its condition holds;
     * {@link NodeRef#then(NodeRef)} gives it one.
     *
     * @param name the node's name, such as {@code "Export landed"}
     * @param options the condition, its durations and the node key
     * @return the node, whose output is its input's, passed through
     * @throws PipelineException if the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef wait(String name, Wait options) {
        return wait(name, List.of(), options);
    }

    /**
     * Adds a {@code wait} node that parks the run until its condition holds, then passes another node's output
     * through.
     *
     * @param name the node's name, such as {@code "Upstream done"}
     * @param input the node whose output it passes through
     * @param options the condition, its durations and the node key
     * @return the node, whose output is its input's, passed through
     * @throws PipelineException if the input belongs to another pipeline, is a condition that routes branches, or is a
     *         sink, a notify or a migrate, which the server refuses an edge from, or the node key is the id of another
     *         node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef wait(String name, NodeRef input, Wait options) {
        return wait(name, List.of(input), options);
    }

    /**
     * Adds a {@code call} node, which runs another pipeline as a step and waits for it to succeed. It reads no other
     * node's output: {@link NodeRef#then(NodeRef)} draws an edge into it to make it start after another node, or from
     * it to a node that starts when the called pipeline has succeeded. Without an edge it starts with the run.
     *
     * @param name the node's name, such as {@code "Load orders"}
     * @param options the pipeline to run, its parameters, its retries and the node key
     * @return the node, whose output is one row about the called pipeline's run
     * @throws PipelineException if the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef call(String name, Call options) {
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.PIPELINE_ID, options.pipelineId());
        putStrings(config, IrFields.PARAMS, options.params());
        options.node().writeRetriesAndTimeout(config);
        return new DatasetRef(add(IrFields.CALL, name, config, null, List.of(), options.node()), this);
    }

    /**
     * Adds a node that a plugin on the server provides, with no input yet; {@link NodeRef#then(NodeRef)} gives a sink,
     * a transform or an action one.
     *
     * @param name the node's name, such as {@code "Orders"}
     * @param options what the node does, its type, its stream, the plugin's settings and the node key
     * @return the node
     * @throws PipelineException if a setting has a value with no JSON form, or the node key is the id of another node
     *         of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef plugin(String name, Plugin options) {
        return plugin(name, List.of(), options);
    }

    /**
     * Adds a node that a plugin on the server provides and that reads another node's output.
     *
     * @param name the node's name, such as {@code "Save"}
     * @param input the node whose output it reads
     * @param options what the node does, its type, its stream, the plugin's settings and the node key
     * @return the node
     * @throws PipelineException if the node is a source, which reads no other node's output; if the input belongs to
     *         another pipeline, is a condition that routes branches, or is a sink, a notify or a migrate, which the
     *         server refuses an edge from; if a setting has a value with no JSON form; or if the node key is the id of
     *         another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef plugin(String name, NodeRef input, Plugin options) {
        return plugin(name, List.of(input), options);
    }

    /**
     * Adds a {@code contract_gate} node with no input yet; {@link NodeRef#then(NodeRef)} gives it one. It takes
     * exactly one, and {@link #validate()} reports a node outside every group that has none. In a {@link Group} the
     * branches of a condition can meet in it, because an item takes only one of them.
     *
     * @param name the node's name, such as {@code "Orders contract"}
     * @param options the contract and the node's options
     * @return the node, whose output is the records the contract clears
     * @throws PipelineException if the contract has no {@code ir_version}, {@code contract}, {@code input} or
     *         {@code rules}, holds a value with no JSON form, or the node key is the id of another node of the
     *         pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef contractGate(String name, ContractGate options) {
        return contractGate(name, List.of(), options);
    }

    /**
     * Adds a {@code contract_gate} node that enforces its contract on another node's output.
     *
     * @param name the node's name, such as {@code "Orders contract"}
     * @param input the node whose output the contract is enforced on
     * @param options the contract and the node's options
     * @return the node, whose output is the records the contract clears
     * @throws PipelineException if the input belongs to another pipeline, is a condition that routes branches, or is a
     *         sink, a notify or a migrate, which the server refuses an edge from, the contract has no {@code
     *         ir_version}, {@code contract}, {@code input} or {@code rules}, holds a value with no JSON form, or the
     *         node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef contractGate(String name, NodeRef input, ContractGate options) {
        return contractGate(name, List.of(input), options);
    }

    /**
     * Adds an {@code apply_pipelines} node, which creates, updates and retires pipelines to match the definitions in
     * its input. The input has one row for each pipeline, with two columns: {@code key}, which names the pipeline from
     * one run to the next, and {@code pipeline}, its definition as {@link #toJson()} returns it. A pipeline whose key
     * is no longer in the input is paused and kept.
     *
     * <pre>{@code
     * DatasetRef definitions = p.sourceFile("Definitions", SourceFile.options().path("/data/pipelines.json")
     *         .format("json"));
     * p.applyPipelines("Apply", definitions, ApplyPipelines.options().apply(ApplyMode.AUTO));
     * }</pre>
     *
     * <p>A run acts with the permissions of the person who last saved this pipeline. The node's output has a row for
     * each pipeline, with the columns {@code key}, {@code pipeline_id}, {@code name}, {@code action} and
     * {@code detail}. A server older than 0.30.0 refuses the node when the pipeline is saved.
     *
     * @param name the node's name, such as {@code "Apply"}
     * @param input the node whose output defines the pipelines
     * @param options who applies the changes, the limits and the node key
     * @return the node
     * @throws PipelineException if the node is added in a group, or the pipeline already has an
     *         {@code apply_pipelines}, which the server refuses; the input belongs to another pipeline, is a condition
     *         that routes branches, or is a sink, a notify or a migrate, which the server refuses an edge from; or the
     *         node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef applyPipelines(String name, NodeRef input, ApplyPipelines options) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(input, "input");
        requireTheOnlyApplier(name);
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.APPLY, options.apply().irValue());
        options.maxPipelines().ifPresent(count -> config.put(IrFields.MAX_PIPELINES, count));
        options.maxNodes().ifPresent(count -> config.put(IrFields.MAX_NODES, count));
        options.allowEmpty().ifPresent(allowed -> config.put(IrFields.ALLOW_EMPTY, allowed));
        options.runOnInputChange().ifPresent(runs -> config.put(IrFields.RUN_ON_INPUT_CHANGE, runs));
        return new DatasetRef(add(IrFields.APPLY_PIPELINES, name, config, null, List.of(input), options.node()), this);
    }

    /**
     * Adds a {@code migrate} node, which copies the rows a query returns from one database into a table of another.
     * The server refuses an edge to or from a {@code migrate}, so the node stands alone.
     *
     * @param name the node's name, such as {@code "Copy events"}
     * @param options the source, the query, the target table, how it is written, what each run reads, the partition
     *        and the node's options
     * @return the node
     * @throws PipelineException if the target URI is of a ClickHouse database and the copy is an upsert, a cdc or has a
     *         delete policy, which all need the upsert ClickHouse does not have; it is of a SQLite database and such a
     *         copy has another dedup policy than {@link DedupPolicy#LATEST}, which SQLite does not know; the options
     *         have a cursor column and are not an upsert, or are a cdc or have a delete policy; they have a delete
     *         policy and no key columns; they have a partition and are not an upsert whose key columns hold the
     *         partition column, create the table, which the server refuses because a retried range could duplicate
     *         rows, or have a cursor column, a cdc or a delete policy; the query has a reference where
     *         {@link Migrate#query(String)} says none can be; or the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef migrate(String name, Migrate options) {
        Objects.requireNonNull(name, "name");
        MigrateRules.requireAllowed(name, options);
        String query = sourceQuery(options);
        SqlReferences.requireBindable(IrFields.MIGRATE + " " + name, query);
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.SOURCE_URI, options.sourceUri());
        config.put(IrFields.DEST_URI, options.targetUri());
        config.put(IrFields.SOURCE_QUERY, query);
        config.put(IrFields.DEST_TABLE, options.table());
        config.put(IrFields.MODE, options.mode().irValue());
        options.sourceConnId().ifPresent(connId -> config.put(IrFields.SOURCE_CONN_ID, connId));
        options.targetConnId().ifPresent(connId -> config.put(IrFields.DEST_CONN_ID, connId));
        if (!options.keyColumns().isEmpty()) {
            options.keyColumns().forEach(config.putArray(IrFields.KEY_COLUMNS)::add);
        }
        options.dialect().ifPresent(dialect -> config.put(IrFields.DIALECT, dialect));
        options.chunkSize().ifPresent(size -> config.put(IrFields.CHUNK_SIZE, size));
        options.createTable().ifPresent(createTable -> config.put(IrFields.CREATE_TABLE, createTable));
        writeChanges(options, config);
        options.node().writeRetriesAndTimeout(config);
        options.partition().ifPresent(partition -> config.set(IrFields.PARTITION, partitionJson(partition)));
        options.node().writePool(config);
        return new DatasetRef(add(IrFields.MIGRATE, name, config, null, List.of(), options.node()), this);
    }

    /**
     * Adds a {@code dbt} node, which runs a dbt command on a dbt project. The server refuses an edge into a
     * {@code dbt}, so the node reads no other node's output; {@link NodeRef#then(NodeRef)} draws an edge from it.
     *
     * @param name the node's name, such as {@code "Models"}
     * @param options the command, the project, the selection, the variables, the profile and the node's options
     * @return the node
     * @throws PipelineException if the node key is the id of another node of the pipeline
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef dbt(String name, Dbt options) {
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.COMMAND, options.command().irValue());
        options.projectDir().ifPresent(projectDir -> config.put(IrFields.PROJECT_DIR, projectDir));
        options.target().ifPresent(target -> config.put(IrFields.TARGET, target));
        options.select().ifPresent(select -> config.put(IrFields.SELECT, select));
        options.profilesDir().ifPresent(profilesDir -> config.put(IrFields.PROFILES_DIR, profilesDir));
        options.vars().ifPresent(vars -> config.put(IrFields.VARS, vars));
        options.connId().ifPresent(connId -> config.put(IrFields.CONN_ID, connId));
        options.targetSchema().ifPresent(schema -> config.put(IrFields.TARGET_SCHEMA, schema));
        options.outputModel().ifPresent(model -> config.put(IrFields.OUTPUT_MODEL, model));
        options.node().writeRetriesAndTimeout(config);
        options.node().writePool(config);
        return new DatasetRef(add(IrFields.DBT, name, config, null, List.of(), options.node()), this);
    }

    /**
     * Adds a {@code task} node that runs a {@code @Task} method, named by the task's display name. The first call
     * packages the pipeline's task project into one task-bundle/v2 archive per task, as
     * {@code brokoli-maven-plugin} does; the node references its task's archive by digest, carries the task's
     * interface, and adds the task's parameters to the pipeline's. {@link #taskBundles()} returns the archives the
     * pipeline's task nodes reference. The server stops the task after 30 seconds;
     * {@link #task(Class, String, TaskNode, NodeRef...)} takes another timeout.
     *
     * <p>A task with several inputs takes a node for each, in the order of the method's parameters. A method that
     * returns a record gives the node several outputs, and {@link NodeRef#output(String)} names one:
     *
     * <pre>{@code
     * NodeRef parts = p.task(Payments.class, "split", payments);
     * p.task(Payments.class, "report", parts.output("orders"), parts.output("refunds"));
     * }</pre>
     *
     * @param taskClass the class that declares the method
     * @param method the method's name, such as {@code "dailyRollup"}
     * @param inputs the nodes the task's inputs come from, in the order of the parameters; a task with one input can
     *        get it later with {@link NodeRef#then(NodeRef)}
     * @return the node
     * @throws PipelineException for the reasons {@link #task(Class, String, TaskNode, NodeRef...)} gives
     * @throws dev.brokoli.bundle.BundleException if the task project cannot be packaged, or its bundle would be over
     *         a cap core applies on upload
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef task(Class<?> taskClass, String method, NodeRef... inputs) {
        return task(taskClass, method, TaskNode.options(), inputs);
    }

    /**
     * Adds a {@code task} node that runs a {@code @Task} method with options of its own, such as retries and a timeout,
     * and is otherwise the node {@link #task(Class, String, NodeRef...)} adds:
     *
     * <pre>{@code
     * p.task(Scores.class, "dailyRollup", TaskNode.options().retries(3).timeout(Duration.ofMinutes(10)), rows);
     * p.task(Scores.class, "scoreCustomer", TaskNode.options().map(NodeMap.over(customers).key("id")));
     * }</pre>
     *
     * <p>With a {@link NodeMap} the task runs once per item of a collection, instead of once over its whole input, and
     * each run's input holds one item. If such a task outputs an artifact, or a collection of artifacts, the node's
     * output has one row per file, and its {@code map_key} column names the item the file came from: the item's value
     * of the map's key, or its position from 0 if the map has no key. A server older than 0.29.0 refuses such a node
     * when the pipeline is saved. A {@code @Task} method cannot declare such an output yet: it returns {@code Rows} or
     * a {@code List} of a record.
     *
     * <p>A task with several inputs takes them in the order of the method's parameters, by name with
     * {@link TaskNode#input(String, NodeRef)}, or the first ones in order and the others by name. Each takes one node.
     * An input whose parameter is {@code @Nullable} may be left out. A task with several inputs or outputs runs once,
     * outside every group, and needs a server 0.37.0 or newer.
     *
     * @param taskClass the class that declares the method
     * @param method the method's name, such as {@code "dailyRollup"}
     * @param options the limits, the collection the task runs once per item of, and the node's options
     * @param inputs the nodes the task's inputs come from, in the order of the parameters, or, if it runs once per
     *        item, the other nodes it runs after, if any
     * @return the node
     * @throws PipelineException if the pipeline has no task project, the project has no such task, the task is given
     *         more nodes than it has inputs, an input it does not have, an input twice, or no node for one of several
     *         inputs that is not {@code @Nullable}, the task has several inputs or outputs and runs once per item or is
     *         in a group, the task runs once per item and declares no input port, which the server refuses, the node
     *         key is the id of another node of the pipeline, an input or a collection belongs to another pipeline, is a
     *         condition that routes branches, is a task with several outputs and names none, or is a sink, a notify or
     *         a migrate, which the server refuses an edge from, the task declares a parameter that another task of the
     *         pipeline declares differently, or a parameter of the run has the name of an input that no node goes into,
     *         which would then be read as that input
     * @throws dev.brokoli.bundle.BundleException if the task project cannot be packaged, or its bundle would be over
     *         a cap core applies on upload
     * @throws NullPointerException if a value is {@code null}
     */
    public NodeRef task(Class<?> taskClass, String method, TaskNode options, NodeRef... inputs) {
        Objects.requireNonNull(taskClass, "taskClass");
        Objects.requireNonNull(method, "method");
        Objects.requireNonNull(options, "options");
        List<NodeRef> from = List.of(inputs);
        from.forEach(this::requireOwn);
        TaskBundle bundle = packaged(taskClass, method).stream()
                .filter(task -> task.className().equals(taskClass.getName()) && task.method().equals(method))
                .findFirst()
                .orElseThrow(() -> new PipelineException(taskClass.getName() + " has no @Task method " + method));
        Map<String, JsonNode> declared = new LinkedHashMap<>();
        bundle.parameters().ifPresent(found -> found.properties().forEach(p -> declared.put(p.getKey(), p.getValue())));
        declared.forEach((parameter, declaration) -> requireSameDeclaration(bundle, parameter, declaration));
        PortRules.requireOnePortWhenRunPerItem(bundle, options.map().isPresent(),
                Optional.ofNullable(openGroups.peek()));
        MapRules.requireMappableTask(bundle, options.map());
        List<PortRules.Input> bound = PortRules.bind(bundle, from, options);
        requireNoParameterReadAsAnInput(bundle, bound, declared.keySet());
        String digest = bundle.digest();
        ObjectNode reference = JSON.objectNode();
        reference.put(IrFields.DIGEST, digest);
        reference.put(IrFields.FORMAT, TaskBundle.FORMAT);
        ObjectNode config = JSON.objectNode();
        config.set(IrFields.TASK_BUNDLE, reference);
        options.node().writeRetriesAndTimeout(config);
        options.maxMemoryMb().ifPresent(megabytes -> config.put(IrFields.MAX_MEMORY_MB, megabytes));
        options.maxCpuTime().ifPresent(cpuTime -> config.put(IrFields.MAX_CPU_SECONDS, cpuTime.toSeconds()));
        options.node().writePool(config);
        MapRules.write(config, options.map());
        List<PortRules.Input> incoming = Stream.concat(bound.stream(),
                MapRules.collections(options.map()).stream().map(PortRules.Input::of)).toList();
        JsonNode nodeInterface = bundle.nodeInterface();
        String id = add(IrFields.TASK, Capabilities.of(IrFields.TASK),
                !PortRules.inputs(nodeInterface).contains(IrFields.INPUT), bundle.name(), config, nodeInterface,
                incoming, options.node());
        parameters.putAll(declared);
        bundles.putIfAbsent(digest, bundle);
        return new NodeRef(id, this);
    }

    /**
     * Adds a {@code group} node, which runs the nodes its body adds once per item of a collection, each run's first
     * node reading the item, and makes its output from the last node's output of every run, as {@link Collect} says.
     * The body is given this pipeline, and every node it adds belongs to the group:
     *
     * <pre>{@code
     * DatasetRef tables = p.sourceDb("Tables", SourceDb.options().query("SELECT table_name FROM tables"));
     * DatasetRef perTable = p.group("Per table", Group.options(NodeMap.over(tables).key("table_name")), g -> {
     *     NodeRef read = g.code("Read", Code.python("output_data = {'columns': columns, 'rows': rows}"));
     *     g.transform("Shape", read, Transform.options());
     * });
     * p.sinkDb("Write", perTable, SinkDb.options().table("all_tables"));
     * }</pre>
     *
     * <p>The group gets an edge from each collection of its map once the body has run. A node inside the group has
     * edges only to nodes of the same group, the group's nodes include one with no input from the group and one with
     * no output to it, and only a group inside the group runs once per item of its own collection, as the server
     * requires. A pipeline with a group is IR 2.3. If the body throws, or the group is refused, the pipeline is left as
     * it was before the group.
     *
     * @param name the group's name, such as {@code "Per table"}
     * @param options the collection, how its items run, how the outputs become the group's output, and the node key
     * @param body adds the group's nodes and draws their edges
     * @return the group
     * @throws PipelineException if a collection belongs to another pipeline, is in another group than the group, or is
     *         a condition that routes branches, a sink, a notify or a migrate, which the server refuses an edge from,
     *         the node key is the id of another node of the pipeline, the body adds no node, or the group's nodes do
     *         not include exactly one with no input from the group and exactly one with no output to it, or a condition
     *         or a contract_gate of the group has more than one input and no condition of the group routes a branch;
     *         the body's own calls throw it for an edge between a node of the group and a node outside it, and for a
     *         node of the group that runs once per item and is not a group
     * @throws NullPointerException if a value is {@code null}
     */
    public DatasetRef group(String name, Group options, Consumer<Pipeline> body) {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(options, "options");
        Objects.requireNonNull(body, "body");
        List<NodeRef> collections = options.map().collections();
        collections.forEach(this::requireOwn);
        Graph before = graph();
        try {
            ObjectNode config = JSON.objectNode();
            MapRules.withCollections(List.of(), config, Optional.of(options.map()));
            String id = add(IrFields.GROUP, name, config, null, List.of(), options.node());
            collects.put(id, options.collect());
            openGroups.push(id);
            try {
                body.accept(this);
            } finally {
                openGroups.pop();
            }
            requireOneFirstAndOneLast(id);
            requireNoInputTooManyWithoutABranch(id);
            Optional<String> enclosing = groupOf(id);
            collections.forEach(collection -> {
                requireSameGroup(collection.nodeId(), id, enclosing);
                EdgeRules.requireAllowed(collection.nodeId(), typeOf(collection), id, IrFields.GROUP, false);
            });
            connect(conditions, nodes.get(id), collections.stream().map(from -> Edge.plain(from, id)).toList());
            return dataset(id, Optional.empty());
        } catch (RuntimeException | Error failed) {
            restore(before);
            throw failed;
        }
    }

    /**
     * The task bundles the pipeline's {@code task} nodes reference, one per digest, in the order the nodes were
     * added. A server runs the pipeline only once it has them.
     *
     * @return the bundles
     */
    public List<TaskBundle> taskBundles() {
        return List.copyOf(bundles.values());
    }

    /**
     * The pipeline's IR as compact JSON, with keys in the order the Python SDK writes them: what a server takes to
     * create the pipeline.
     *
     * @return the IR
     */
    public String toJson() {
        return WRITER.writeValueAsString(compile());
    }

    /**
     * The pipeline's IR normalized and rendered canonically, as core's {@code ir-canonicalization.md} sections 1
     * and 2 say: the text whose digest {@link #digest()} is, and that two versions of a pipeline are compared by.
     *
     * @return the canonical rendering, ending in one newline
     * @throws dev.brokoli.bundle.BundleException if a name or value has text that is not valid Unicode
     */
    public String render() {
        return CanonicalJson.render(Normalization.normalize(compile()));
    }

    /**
     * The pipeline's digest, as core's {@code ir-canonicalization.md} section 3 says: {@code sha256:} and the
     * SHA-256 of {@link #render()}. Two pipelines with the same digest deploy the same thing.
     *
     * @return the digest
     * @throws dev.brokoli.bundle.BundleException if a name or value has text that is not valid Unicode
     */
    public String digest() {
        return CanonicalJson.digest(Normalization.normalize(compile()));
    }

    /**
     * The problems the server would refuse this pipeline for that depend on the whole pipeline, so no single call can
     * refuse them: a pipeline with no node, with a {@code contract_gate} or a {@code condition} that has no input, with
     * no node to start with, or with more than one node where a node has no edge. A {@code migrate}, a {@code call}, a
     * {@code bash}, a {@code dbt} and an action of a plugin need no edge. A server older than 0.37.0 refuses such a
     * {@code bash}, {@code dbt} or action, and one older than 0.32.0 such a {@code call}. A pipeline can start with a
     * node that reads data without an input, such as a source, a {@code dbt} or a {@code migrate}, with a {@code call}
     * or an action of a plugin that no edge leads to, or with such a {@code code}, {@code bash} or {@code wait}, which
     * a server older than 0.32.0 refuses. It cannot start with a {@code task}, because a {@code @Task} method takes an
     * input, unless the method has several and each of them is {@code @Nullable}. Only the nodes outside every group
     * count, as in the Python SDK: the nodes of a group are checked when the group is added. Every other problem the
     * builder knows of is refused by the call that makes it. A pipeline with no problem here can still be refused for
     * what only the server knows, such as a connection it does not have.
     *
     * <p>In a pipeline of IR 2.1 or later, which is one with a branch, a group or a {@code task} node, the server also
     * refuses a {@code condition} with a blank expression and an edge drawn from one with
     * {@link NodeRef#then(NodeRef)}, so both are problems there.
     *
     * @return the problems, in the order the server reports them, or an empty list
     */
    public List<String> validate() {
        List<Node> outside = outsideGroups();
        if (outside.isEmpty()) {
            return List.of("pipeline " + name + " has no node, and the server refuses a pipeline without one");
        }
        List<String> problems = new ArrayList<>();
        Set<String> fed = edges.stream().map(Edge::to).collect(Collectors.toSet());
        if (!irVersion().equals(IR_VERSION)) {
            List<String> gates = outside.stream().map(Node::id).filter(conditions::containsKey).toList();
            problems.addAll(ConditionalRouting.unroutedProblems(gates, conditions, edges, irVersion()));
        }
        outside.stream()
                .filter(node -> ADDED_BEFORE_THEIR_ONE_INPUT.contains(node.type()) && !fed.contains(node.id()))
                .forEach(node -> problems.add("node " + node.id() + " has no input, and a " + node.type()
                        + " takes exactly one"));
        if (outside.stream().noneMatch(node -> node.isSource()
                || node.runsWithoutInput() && !fed.contains(node.id()))) {
            problems.add("pipeline " + name + " has no node to start with, such as a source, a dbt, a migrate, a"
                    + " task with no input port, or a code, bash, wait, call or action of a plugin that no edge leads"
                    + " to, and the server refuses a pipeline without one");
        }
        if (outside.size() > 1) {
            Set<String> connected = new HashSet<>();
            edges.forEach(edge -> {
                connected.add(edge.from());
                connected.add(edge.to());
            });
            outside.stream()
                    .filter(node -> !node.standsAlone() && !connected.contains(node.id()))
                    .forEach(node -> problems.add("node " + node.id() + " has no edge, and the server refuses a node"
                            + " with no edge in a pipeline of more than one node, unless it is a migrate, a call, a"
                            + " bash, a dbt or an action of a plugin"));
        }
        return List.copyOf(problems);
    }

    String pipelineId() {
        return pipelineId;
    }

    NodeRef output(NodeRef node, String name) {
        Objects.requireNonNull(name, "name");
        requireOwn(node);
        List<String> outputs = PortRules.outputs(nodes.get(node.nodeId()).nodeInterface());
        if (!outputs.contains(name)) {
            throw new PipelineException("node " + node.nodeId() + " has no output " + name + ", it has "
                    + String.join(", ", outputs));
        }
        return outputs.equals(List.of(IrFields.RESULT)) ? node
                : new NodeRef(node.nodeId(), this, Optional.of(name));
    }

    void edge(NodeRef from, NodeRef to) {
        Objects.requireNonNull(to, "target");
        requireOwn(from);
        requireOwn(to);
        requireSameGroup(from.nodeId(), to.nodeId(), groupOf(to.nodeId()));
        EdgeRules.requireAllowed(from.nodeId(), typeOf(from), to.nodeId(), typeOf(to),
                nodes.get(to.nodeId()).takesNoEdgeFrom(from));
        Edge edge = Edge.plain(from, to.nodeId());
        if (!branchesMayMeetIn(to)) {
            EdgeRules.requireInputLeft(edge, typeOf(to), edges);
        }
        EdgeRules.requireAcyclic(from.nodeId(), to.nodeId(), edges);
        connect(conditions, nodes.get(to.nodeId()), List.of(edge));
    }

    void branch(ConditionRef gate, NodeRef target, boolean selected) {
        Objects.requireNonNull(target, "target");
        requireOwn(gate);
        requireOwn(target);
        requireSameGroup(gate.nodeId(), target.nodeId(), groupOf(target.nodeId()));
        EdgeRules.requireAllowed(gate.nodeId(), typeOf(gate), target.nodeId(), typeOf(target),
                nodes.get(target.nodeId()).takesNoEdgeFrom(gate));
        EdgeRules.requireAcyclic(gate.nodeId(), target.nodeId(), edges);
        ConditionalRouting.requireBranchTarget(gate.nodeId(), target.nodeId(), conditions, edges);
        connect(conditions, nodes.get(target.nodeId()), List.of(Edge.branch(gate, target.nodeId(), selected)));
    }

    private DatasetRef transform(String name, List<NodeRef> inputs, Transform options) {
        Objects.requireNonNull(name, "name");
        ObjectNode config = JSON.objectNode();
        if (!options.rules().isEmpty()) {
            config.set(IrFields.RULES, TransformRules.parse(name, options.rules()));
        }
        options.node().writeRetriesAndTimeout(config);
        return new DatasetRef(add(IrFields.TRANSFORM, name, config, null, inputs, options.node()), this);
    }

    private DatasetRef plugin(String name, List<NodeRef> inputs, Plugin options) {
        Objects.requireNonNull(name, "name");
        ObjectNode config = (ObjectNode) JsonValues.of(options.type() + " " + name + ": " + IrFields.CONFIG,
                options.config());
        options.stream().ifPresent(stream -> config.put(IrFields.STREAM, stream));
        return new DatasetRef(add(options.type(), Capabilities.of(options.kind()), options.kind() == PluginKind.ACTION,
                name, config, null, inputs.stream().map(PortRules.Input::of).toList(), options.node()), this);
    }

    private NodeRef sinkFile(String name, List<NodeRef> inputs, SinkFile options) {
        Objects.requireNonNull(name, "name");
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.PATH, options.path());
        config.put(IrFields.FORMAT, options.format());
        options.compress().ifPresent(compress -> config.put(IrFields.COMPRESS, compress));
        options.connId().ifPresent(connId -> config.put(IrFields.CONN_ID, connId));
        options.table().ifPresent(table -> config.put(IrFields.TABLE, table));
        options.dialect().ifPresent(dialect -> config.put(IrFields.DIALECT, dialect));
        options.createTable().ifPresent(create -> config.put(IrFields.CREATE_TABLE, create));
        options.batchSize().ifPresent(rows -> config.put(IrFields.BATCH_SIZE, rows));
        options.partSizeMb().ifPresent(size -> config.put(IrFields.PART_SIZE_MB, size));
        options.node().writeRetriesAndTimeout(config);
        options.node().writePool(config);
        SinkMapRules.requireWritable(IrFields.SINK_FILE, name, config, inputs, options.map());
        List<NodeRef> from = MapRules.withCollections(inputs, config, options.map());
        return new NodeRef(add(IrFields.SINK_FILE, name, config, null, from, options.node()), this);
    }

    private NodeRef bash(String name, List<NodeRef> inputs, Bash options) {
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.COMMAND, options.command());
        options.workingDir().ifPresent(workingDir -> config.put(IrFields.WORKING_DIR, workingDir));
        putStrings(config, IrFields.ENV, options.env());
        options.maxMemoryMb().ifPresent(megabytes -> config.put(IrFields.MAX_MEMORY_MB, megabytes));
        options.maxCpuTime().ifPresent(cpuTime -> config.put(IrFields.MAX_CPU_SECONDS, cpuTime.toSeconds()));
        options.node().writeRetriesAndTimeout(config);
        options.node().writePool(config);
        return new NodeRef(add(IrFields.BASH, name, config, null, inputs, options.node()), this);
    }

    private NodeRef qualityCheck(String name, List<NodeRef> inputs, QualityCheck options) {
        Objects.requireNonNull(name, "name");
        ObjectNode config = JSON.objectNode();
        if (!options.rules().isEmpty()) {
            config.set(IrFields.RULES, JsonValues.rules(IrFields.QUALITY_CHECK + " " + name + ": " + IrFields.RULES,
                    options.rules()));
        }
        options.node().writeRetriesAndTimeout(config);
        return new NodeRef(add(IrFields.QUALITY_CHECK, name, config, null, inputs, options.node()), this);
    }

    private NodeRef sinkDb(String name, List<NodeRef> inputs, SinkDb options) {
        Objects.requireNonNull(name, "name");
        String node = IrFields.SINK_DB + " " + name;
        options.uri().ifPresent(uri -> DatabaseWrites.requireWritable(node, "the URI", uri, options.mode()));
        options.uri().filter(uri -> options.mode() == WriteMode.UPSERT)
                .ifPresent(uri -> DatabaseWrites.requireDedup(node, "the URI", uri, options.dedupPolicy()));
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.TABLE, options.table());
        config.put(IrFields.MODE, options.mode().irValue());
        options.connId().ifPresent(connId -> config.put(IrFields.CONN_ID, connId));
        options.uri().ifPresent(uri -> config.put(IrFields.URI, uri));
        if (!options.keyColumns().isEmpty()) {
            options.keyColumns().forEach(config.putArray(IrFields.KEY_COLUMNS)::add);
        }
        options.truncate().ifPresent(truncate -> config.put(IrFields.TRUNCATE, truncate));
        options.node().writeRetriesAndTimeout(config);
        options.createTable().ifPresent(createTable -> config.put(IrFields.CREATE_TABLE, createTable));
        options.tableEngine().ifPresent(engine -> config.put(IrFields.TABLE_ENGINE, engine));
        options.dedupPolicy().ifPresent(policy -> config.put(IrFields.DEDUP_POLICY, policy.irValue()));
        options.node().writePool(config);
        SinkMapRules.requireWritable(IrFields.SINK_DB, name, config, inputs, options.map());
        List<NodeRef> from = MapRules.withCollections(inputs, config, options.map());
        return new NodeRef(add(IrFields.SINK_DB, name, config, null, from, options.node()), this);
    }

    private NodeRef sinkApi(String name, List<NodeRef> inputs, SinkApi options) {
        Objects.requireNonNull(name, "name");
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.URL, options.url());
        config.put(IrFields.METHOD, options.method());
        options.body().ifPresent(body -> config.set(IrFields.BODY_TEMPLATE,
                BodyTemplates.of(IrFields.SINK_API + " " + name, body)));
        putStrings(config, IrFields.HEADERS, options.headers());
        options.connId().ifPresent(connId -> config.put(IrFields.CONN_ID, connId));
        options.batchSize().ifPresent(size -> config.put(IrFields.BATCH_SIZE, size));
        options.authUser().ifPresent(user -> config.put(IrFields.AUTH_USER, user));
        options.authPassword().ifPresent(password -> config.put(IrFields.AUTH_PASSWORD, password));
        options.node().writeRetriesAndTimeout(config);
        options.node().writePool(config);
        SinkMapRules.requireWritable(IrFields.SINK_API, name, config, inputs, options.map());
        List<NodeRef> from = MapRules.withCollections(inputs, config, options.map());
        return new NodeRef(add(IrFields.SINK_API, name, config, null, from, options.node()), this);
    }

    private NodeRef code(String name, List<NodeRef> inputs, Code options) {
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.LANGUAGE, options.language().irValue());
        config.put(IrFields.SCRIPT, options.script());
        options.pythonPath().ifPresent(pythonPath -> config.put(IrFields.PYTHON_PATH, pythonPath));
        options.node().writeRetriesAndTimeout(config);
        options.nodePath().ifPresent(nodePath -> config.put(IrFields.NODE_PATH, nodePath));
        options.maxMemoryMb().ifPresent(megabytes -> config.put(IrFields.MAX_MEMORY_MB, megabytes));
        options.maxCpuTime().ifPresent(cpuTime -> config.put(IrFields.MAX_CPU_SECONDS, cpuTime.toSeconds()));
        options.node().writePool(config);
        List<NodeRef> from = MapRules.withCollections(inputs, config, options.map());
        return new NodeRef(add(IrFields.CODE, name, config, null, from, options.node()), this);
    }

    private NodeRef notify(String name, List<NodeRef> inputs, Notify options) {
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.NOTIFY_TYPE, options.type().irValue());
        config.put(IrFields.WEBHOOK_URL, options.webhookUrl());
        options.message().ifPresent(message -> config.put(IrFields.MESSAGE, message));
        options.channel().ifPresent(channel -> config.put(IrFields.CHANNEL, channel));
        options.node().writeRetriesAndTimeout(config);
        return new NodeRef(add(IrFields.NOTIFY, name, config, null, inputs, options.node()), this);
    }

    private ConditionRef conditionNode(String name, List<NodeRef> inputs, Condition options) {
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.EXPRESSION, options.expression());
        return new ConditionRef(add(IrFields.CONDITION, name, config, null, inputs, options.node()), this);
    }

    private DatasetRef wait(String name, List<NodeRef> inputs, Wait options) {
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.CONDITION, options.condition().irValue());
        options.path().ifPresent(path -> config.put(IrFields.PATH, path));
        options.url().ifPresent(url -> config.put(IrFields.URL, url));
        options.expectStatus().ifPresent(status -> config.put(IrFields.EXPECT_STATUS, status));
        options.offset().ifPresent(offset -> config.put(IrFields.OFFSET, offset));
        options.pipelineId().ifPresent(id -> config.put(IrFields.PIPELINE_ID, id));
        options.pollInterval().ifPresent(interval -> config.put(IrFields.POLL_INTERVAL, interval));
        options.timeout().ifPresent(timeout -> config.put(IrFields.TIMEOUT, timeout));
        return new DatasetRef(add(IrFields.WAIT, name, config, null, inputs, options.node()), this);
    }

    private DatasetRef contractGate(String name, List<NodeRef> inputs, ContractGate options) {
        Objects.requireNonNull(name, "name");
        String path = IrFields.CONTRACT_GATE + " " + name + ": " + IrFields.CONTRACT;
        JsonNode contract = JsonValues.of(path, options.contract());
        List<String> missing = CONTRACT_KEYS.stream().filter(key -> !contract.has(key)).toList();
        if (!missing.isEmpty()) {
            throw new PipelineException(path + " is missing " + String.join(", ", missing) + "; an actually-fine"
                    + " contract has ir_version, contract, input and rules");
        }
        ObjectNode config = JSON.objectNode();
        config.set(IrFields.CONTRACT, contract);
        options.node().writeRetriesAndTimeout(config);
        return new DatasetRef(add(IrFields.CONTRACT_GATE, name, config, null, inputs, options.node()), this);
    }

    private void requireTheOnlyApplier(String name) {
        String node = IrFields.APPLY_PIPELINES + " " + name + ": ";
        if (!openGroups.isEmpty()) {
            throw new PipelineException(node + "it is in group " + openGroups.peek() + ", which the server refuses"
                    + " because the node applies every pipeline its input defines at once; add it outside the group");
        }
        nodes.values().stream().filter(other -> other.type().equals(IrFields.APPLY_PIPELINES)).findFirst()
                .ifPresent(other -> {
                    throw new PipelineException(node + "pipeline " + this.name + " already has the apply_pipelines "
                            + other.id() + ", and the server refuses a second, because each would retire the pipelines"
                            + " the other made");
                });
    }

    private static String sourceQuery(Migrate options) {
        return options.query().isEmpty()
                ? options.sourceTable().map(table -> "SELECT * FROM " + table).orElse("")
                : options.query();
    }

    private static void writeChanges(Migrate options, ObjectNode config) {
        options.cursorColumn().ifPresent(column -> {
            config.put(IrFields.INCREMENTAL, true);
            config.put(IrFields.CURSOR_COLUMN, column);
        });
        options.cursorNullPolicy().ifPresent(policy -> config.put(IrFields.CURSOR_NULL_POLICY, policy.irValue()));
        options.driftPolicy().ifPresent(policy -> config.put(IrFields.DRIFT_POLICY, policy.irValue()));
        options.deletePolicy().ifPresent(policy -> config.put(IrFields.DELETE_POLICY, policy.irValue()));
        options.routeRejects().ifPresent(route -> config.put(IrFields.ROUTE_REJECTS, route));
        options.sourceTable().ifPresent(table -> {
            config.put(IrFields.CDC, true);
            config.put(IrFields.SOURCE_TABLE, table);
        });
        options.cdcMaxBatch().ifPresent(changes -> config.put(IrFields.CDC_MAX_BATCH, changes));
        options.dedupPolicy().ifPresent(policy -> config.put(IrFields.DEDUP_POLICY, policy.irValue()));
    }

    private static ObjectNode partitionJson(MigratePartition partition) {
        ObjectNode json = JSON.objectNode();
        json.put(IrFields.COLUMN, partition.column());
        json.put(IrFields.STRATEGY, partition.strategy().irValue());
        ArrayNode boundaries = json.putArray(IrFields.BOUNDARIES);
        for (Object boundary : partition.boundaries()) {
            if (boundary instanceof Long whole) {
                boundaries.add(whole);
            } else if (boundary instanceof Double number) {
                boundaries.add(number);
            } else {
                boundaries.add((String) boundary);
            }
        }
        partition.maxParallel().ifPresent(parallel -> json.put(IrFields.MAX_PARALLEL, parallel));
        return json;
    }

    private Optional<DatasetSchema> joinSchema(String name, NodeRef left, NodeRef right, Join options) {
        DatasetSchema leftSchema = schemas.get(left.nodeId());
        DatasetSchema rightSchema = schemas.get(right.nodeId());
        if (leftSchema == null || rightSchema == null) {
            return Optional.empty();
        }
        return Optional.of(DatasetSchemas.join(name, leftSchema, rightSchema, options));
    }

    private static void writeSchema(ObjectNode config, Optional<DatasetSchema> schema) {
        schema.ifPresent(declared -> config.set(IrFields.SCHEMA, DatasetSchemas.json(declared)));
    }

    private DatasetRef dataset(String id, Optional<DatasetSchema> schema) {
        schema.ifPresent(declared -> schemas.put(id, declared));
        return new DatasetRef(id, this);
    }

    private static ObjectNode request(String name, String response, ApiRequest options) {
        Objects.requireNonNull(name, "name");
        ObjectNode config = JSON.objectNode();
        config.put(IrFields.URL, options.url());
        config.put(IrFields.METHOD, options.method());
        config.put(IrFields.RESPONSE, response);
        putStrings(config, IrFields.HEADERS, options.headers());
        options.body().ifPresent(body -> config.set(IrFields.BODY,
                JsonValues.of(IrFields.SOURCE_API + " " + name + ": " + IrFields.BODY, body)));
        options.connId().ifPresent(connId -> config.put(IrFields.CONN_ID, connId));
        putStrings(config, IrFields.PARAMS, options.params());
        return config;
    }

    private static void writeFetch(ObjectNode config, ApiRequest options) {
        options.node().writeRetriesAndTimeout(config);
        options.sourceType().ifPresent(sourceType -> config.put(IrFields.SOURCE_TYPE, sourceType));
        options.node().writePool(config);
    }

    private static void putStrings(ObjectNode config, String field, Map<String, String> values) {
        if (!values.isEmpty()) {
            ObjectNode object = config.putObject(field);
            new TreeMap<>(values).forEach(object::put);
        }
    }

    private String add(String type, String nodeName, ObjectNode config, JsonNode nodeInterface,
            List<NodeRef> inputs, NodeOptions options) {
        return add(type, Capabilities.of(type), Capabilities.runsWithoutInput(type), nodeName, config, nodeInterface,
                inputs.stream().map(PortRules.Input::of).toList(), options);
    }

    private String add(String type, List<String> capabilities, boolean runsWithoutInput, String nodeName,
            ObjectNode config, JsonNode nodeInterface, List<PortRules.Input> incoming, NodeOptions options) {
        Objects.requireNonNull(nodeName, "name");
        List<NodeRef> inputs = incoming.stream().map(PortRules.Input::node).toList();
        SinkMapRules.requireGroupedSink(type, nodeName, config);
        inputs.forEach(this::requireOwn);
        String id = options.nodeKey().map(this::requireFreeKey)
                .orElseGet(() -> NodeIds.base(nodeName) + SEPARATOR + nextCounter(nodeName));
        Optional<String> group = Optional.ofNullable(openGroups.peek());
        group.filter(enclosing -> !type.equals(IrFields.GROUP) && config.has(IrFields.MAP)).ifPresent(enclosing -> {
            throw new PipelineException("node " + id + " is in group " + enclosing + " and runs once per item of a"
                    + " collection, which the server refuses for a node in a group unless it is a group; give the"
                    + " map to the group, or add the node outside it");
        });
        inputs.forEach(input -> requireSameGroup(input.nodeId(), id, group));
        Node added = new Node(id, type, nodeName, config, capabilities, runsWithoutInput, nodeInterface);
        inputs.forEach(input -> EdgeRules.requireAllowed(input.nodeId(), typeOf(input), id, type,
                added.takesNoEdgeFrom(input)));
        Map<String, String> routing = new HashMap<>(conditions);
        if (type.equals(IrFields.CONDITION)) {
            routing.put(id, config.path(IrFields.EXPRESSION).stringValue());
        }
        connect(routing, added, incoming.stream().map(input -> input.edgeTo(id)).toList());
        if (options.nodeKey().isEmpty()) {
            counters.put(NodeIds.base(nodeName), nextCounter(nodeName));
        }
        conditions.putAll(routing);
        nodes.put(id, added);
        group.ifPresent(enclosing -> enclosingGroups.put(id, enclosing));
        return id;
    }

    private Optional<String> groupOf(String nodeId) {
        return Optional.ofNullable(enclosingGroups.get(nodeId));
    }

    private void requireSameGroup(String from, String to, Optional<String> toGroup) {
        Optional<String> fromGroup = groupOf(from);
        if (!fromGroup.equals(toGroup)) {
            throw new PipelineException("the server refuses the edge " + from + EdgeRules.ARROW + to + ": " + from
                    + fromGroup.map(enclosing -> " is in group " + enclosing).orElse(" is in no group") + " and " + to
                    + toGroup.map(enclosing -> " is in group " + enclosing).orElse(" is in no group")
                    + ", and a group's nodes have edges only to nodes of the same group; the group gets its input"
                    + " from its map, and the nodes after it read its output");
        }
    }

    private boolean branchesMayMeetIn(NodeRef target) {
        return !typeOf(target).equals(IrFields.JOIN) && groupOf(target.nodeId())
                .filter(group -> openGroups.contains(group) || routesABranch(group)).isPresent();
    }

    private boolean routesABranch(String group) {
        return edges.stream().anyMatch(edge -> edge.condition().isPresent()
                && groupOf(edge.from()).equals(Optional.of(group)));
    }

    private void requireNoInputTooManyWithoutABranch(String group) {
        if (routesABranch(group)) {
            return;
        }
        List<Edge> drawn = new ArrayList<>();
        edges.stream().filter(edge -> groupOf(edge.to()).equals(Optional.of(group))).forEach(edge -> {
            EdgeRules.requireInputLeft(edge, nodes.get(edge.to()).type(), drawn);
            drawn.add(edge);
        });
    }

    private void requireOneFirstAndOneLast(String group) {
        List<String> members = nodes.keySet().stream().filter(id -> groupOf(id).equals(Optional.of(group))).toList();
        if (members.isEmpty()) {
            throw new PipelineException("group " + group + " has no node, and the server refuses a group without one;"
                    + " add the group's nodes in its body");
        }
        List<String> first = members.stream()
                .filter(id -> edges.stream().noneMatch(edge -> edge.to().equals(id))).toList();
        if (first.size() != 1) {
            throw new PipelineException("group " + group + " has " + first.size() + " nodes with no input from the"
                    + " group " + first + ", and the server refuses a group without exactly one, the node each item"
                    + " goes to; draw edges between them so the group starts at one node");
        }
        List<String> last = members.stream()
                .filter(id -> edges.stream().noneMatch(edge -> edge.from().equals(id))).toList();
        if (last.size() != 1) {
            throw new PipelineException("group " + group + " has " + last.size() + " nodes with no output to the"
                    + " group " + last + ", and the server refuses a group without exactly one, the node whose output"
                    + " is the group's output; draw edges so the group ends at one node");
        }
    }

    private String requireFreeKey(String nodeKey) {
        if (nodes.containsKey(nodeKey)) {
            throw new PipelineException("pipeline " + name + " already has a node with the id " + nodeKey
                    + "; give the node another key");
        }
        return nodeKey;
    }

    private void connect(Map<String, String> routing, Node to, List<Edge> added) {
        List<Edge> drawn = new ArrayList<>(edges);
        for (Edge edge : added) {
            if (drawn.contains(edge)) {
                continue;
            }
            if (drawn.stream().anyMatch(other -> other.joinsTheNodesOf(edge)
                    && !other.condition().equals(edge.condition()))) {
                throw new PipelineException("the edge " + edge + " cannot belong to more than one branch");
            }
            PortRules.requirePorts(edge, nodes.get(edge.from()).nodeInterface(), to.nodeInterface(),
                    to.config().has(IrFields.MAP), drawn);
            drawn.add(edge);
        }
        ConditionalRouting.requireValid(routing, drawn, enclosingGroups.keySet());
        edges.clear();
        edges.addAll(drawn);
    }

    private int nextCounter(String nodeName) {
        String base = NodeIds.base(nodeName);
        int counter = counters.getOrDefault(base, 0);
        do {
            counter++;
        } while (nodes.containsKey(base + SEPARATOR + counter));
        return counter;
    }

    private String typeOf(NodeRef node) {
        return nodes.get(node.nodeId()).type();
    }

    private void requireOwn(NodeRef node) {
        if (node.pipeline() != this || !nodes.containsKey(node.nodeId())) {
            throw new PipelineException("nodes from different pipelines cannot be connected: " + node.nodeId()
                    + " is not a node of pipeline " + name);
        }
    }

    private List<TaskBundle> packaged(Class<?> taskClass, String method) {
        if (packaged == null) {
            if (project == null) {
                throw new PipelineException("pipeline " + name + " has no task project to package "
                        + taskClass.getName() + "." + method + " from; give it one with Pipeline.builder(name)"
                        + ".project(TaskProject.of(classesDirectory, jars))");
            }
            packaged = TaskBundles.of(project.classesDirectory(), project.jars(), BuilderVersion.BUILDER);
        }
        return packaged;
    }

    private void requireNoParameterReadAsAnInput(TaskBundle bundle, List<PortRules.Input> bound,
            Set<String> declared) {
        Set<String> names = new HashSet<>(parameters.keySet());
        names.addAll(declared);
        if (names.isEmpty()) {
            names.addAll(params.keySet());
        }
        List<String> given = bound.stream().flatMap(input -> input.port().stream()).toList();
        requireNoParameterReadAsAnInput(bundle.name(), bundle.nodeInterface(), given, names);
        nodes.values().stream().filter(node -> node.nodeInterface() != null).forEach(node -> {
            List<String> fed = edges.stream().filter(edge -> edge.to().equals(node.id()))
                    .flatMap(edge -> edge.toPort().stream()).toList();
            requireNoParameterReadAsAnInput(node.name(), node.nodeInterface(), fed, names);
        });
    }

    private static void requireNoParameterReadAsAnInput(String task, JsonNode nodeInterface, List<String> given,
            Set<String> parameterNames) {
        PortRules.withoutANode(nodeInterface, given).stream().filter(parameterNames::contains).findFirst()
                .ifPresent(name -> {
                    throw new PipelineException("no node goes into the input " + name + " of task " + task
                            + ", and the run has a parameter with that name, which the task would read as the input;"
                            + " give the input a node, or the parameter another name");
                });
    }

    private void requireSameDeclaration(TaskBundle bundle, String parameter, JsonNode declaration) {
        JsonNode existing = parameters.get(parameter);
        if (existing != null && !existing.equals(declaration)) {
            throw new PipelineException("parameter " + parameter + " of " + bundle.className() + "."
                    + bundle.method() + " is declared as " + declaration + ", but another task of pipeline " + name
                    + " declares it as " + existing + "; give the parameters different names");
        }
    }

    private ObjectNode compile() {
        ObjectNode ir = JSON.objectNode();
        ir.put(IrFields.PIPELINE_ID, pipelineId);
        ir.put(IrFields.NAME, name);
        ir.put(IrFields.DESCRIPTION, description);
        ir.put(IrFields.SCHEDULE, schedule);
        ir.put(IrFields.ENABLED, enabled);
        ir.put(IrFields.IR_VERSION, irVersion());
        writeNodesAndEdges(ir, Optional.empty());
        ArrayNode tagList = ir.putArray(IrFields.TAGS);
        tags.forEach(tagList::add);
        ArrayNode dependsOnList = ir.putArray(IrFields.DEPENDS_ON);
        dependsOn.forEach(dependsOnList::add);
        if (!dependencyRules.isEmpty()) {
            ArrayNode rules = ir.putArray(IrFields.DEPENDENCY_RULES);
            dependencyRules.forEach(dependency -> rules.add(DependencyRules.json(dependency)));
        }
        putStrings(ir, IrFields.PARAMS, params);
        if (!scheduleTimezone.isEmpty()) {
            ir.put(IrFields.SCHEDULE_TIMEZONE, scheduleTimezone);
        }
        if (catchUp) {
            ir.put(IrFields.CATCHUP, true);
        }
        if (overlap != Overlap.ALLOW) {
            ir.put(IrFields.OVERLAP, overlap.irValue());
        }
        if (!slaDeadline.isEmpty()) {
            ir.put(IrFields.SLA_DEADLINE, slaDeadline);
            ir.put(IrFields.SLA_TIMEZONE, slaTimezone);
        }
        if (!hooks.isEmpty()) {
            ObjectNode hookMap = ir.putObject(IrFields.HOOKS);
            hooks.forEach((event, hook) -> hookMap.set(event, hookJson(hook)));
        }
        if (webhook) {
            ir.put(IrFields.WEBHOOK_TOKEN, "");
        }
        if (!parameters.isEmpty()) {
            ObjectNode parameterMap = ir.putObject(IrFields.PARAMETERS);
            parameters.forEach((parameter, declaration) -> parameterMap.set(parameter, declaration.deepCopy()));
        }
        return ir;
    }

    private void writeNodesAndEdges(ObjectNode json, Optional<String> group) {
        ArrayNode nodeList = json.putArray(IrFields.NODES);
        nodes.values().stream()
                .filter(node -> groupOf(node.id()).equals(group))
                .forEach(node -> nodeList.add(nodeJson(node)));
        ArrayNode edgeList = json.putArray(IrFields.EDGES);
        edges.stream()
                .filter(edge -> groupOf(edge.from()).equals(group))
                .forEach(edge -> edgeList.add(edge.toJson()));
    }

    private ObjectNode nodeJson(Node node) {
        ObjectNode json = node.toJson();
        if (node.type().equals(IrFields.GROUP)) {
            json.put(IrFields.COLLECT, collects.get(node.id()).irValue());
            writeNodesAndEdges(json, Optional.of(node.id()));
        }
        return json;
    }

    private List<Node> outsideGroups() {
        return nodes.values().stream().filter(node -> groupOf(node.id()).isEmpty()).toList();
    }

    private Graph graph() {
        return new Graph(new LinkedHashMap<>(nodes), new ArrayList<>(edges), new HashMap<>(counters),
                new LinkedHashMap<>(parameters), new LinkedHashMap<>(bundles), new HashMap<>(schemas),
                new HashMap<>(conditions), new HashMap<>(enclosingGroups), new HashMap<>(collects));
    }

    private void restore(Graph graph) {
        replace(nodes, graph.nodes());
        edges.clear();
        edges.addAll(graph.edges());
        replace(counters, graph.counters());
        replace(parameters, graph.parameters());
        replace(bundles, graph.bundles());
        replace(schemas, graph.schemas());
        replace(conditions, graph.conditions());
        replace(enclosingGroups, graph.enclosingGroups());
        replace(collects, graph.collects());
    }

    private static <K, V> void replace(Map<K, V> current, Map<K, V> before) {
        current.clear();
        current.putAll(before);
    }

    private String irVersion() {
        if (nodes.values().stream().anyMatch(node -> node.type().equals(IrFields.GROUP))) {
            return MAPPED_GROUPS_IR_VERSION;
        }
        if (usesTaskInterfaces()) {
            return TASK_INTERFACE_IR_VERSION;
        }
        return edges.stream().anyMatch(edge -> edge.condition().isPresent()) ? CONDITIONAL_ROUTING_IR_VERSION
                : IR_VERSION;
    }

    private boolean usesTaskInterfaces() {
        return nodes.values().stream().anyMatch(node -> node.nodeInterface() != null);
    }

    private static void writePagination(ObjectNode config, Pagination pagination) {
        ObjectNode json = config.putObject(IrFields.PAGINATION);
        json.put(IrFields.STRATEGY, pagination.strategy().irValue());
        pagination.pageSize().ifPresent(pageSize -> json.put(IrFields.PAGE_SIZE, pageSize));
        pagination.maxRecords().ifPresent(maxRecords -> json.put(IrFields.MAX_RECORDS, maxRecords));
        pagination.offsetParam().ifPresent(offsetParam -> json.put(IrFields.OFFSET_PARAM, offsetParam));
        pagination.limitParam().ifPresent(limitParam -> json.put(IrFields.LIMIT_PARAM, limitParam));
        pagination.endFlag().ifPresent(endFlag -> json.put(IrFields.END_FLAG, endFlag));
        pagination.cursorPath().ifPresent(cursorPath -> json.put(IrFields.CURSOR_PATH, cursorPath));
        pagination.cursorParam().ifPresent(cursorParam -> json.put(IrFields.CURSOR_PARAM, cursorParam));
        pagination.pageParam().ifPresent(pageParam -> json.put(IrFields.PAGE_PARAM, pageParam));
        pagination.start().ifPresent(start -> json.put(IrFields.START, start));
        pagination.totalPagesPath().ifPresent(path -> json.put(IrFields.TOTAL_PAGES_PATH, path));
        pagination.nextPath().ifPresent(nextPath -> json.put(IrFields.NEXT_PATH, nextPath));
        pagination.rel().ifPresent(rel -> json.put(IrFields.REL, rel));
        pagination.execution().filter(execution -> !execution.isEmpty())
                .ifPresent(execution -> writeExecution(config.withObjectProperty(IrFields.EXECUTION), execution));
    }

    private static void writeProfile(ObjectNode config, ExecutionProfile profile) {
        ProfileKind kind = profile.kind();
        config.put(IrFields.TIMEOUT, ProfileKind.TIMEOUT.toSeconds());
        config.put(IrFields.MAX_RETRIES, kind.retries());
        config.put(IrFields.RETRY_BACKOFF, ProfileKind.RETRY_BACKOFF.irValue());
        config.put(IrFields.RETRY_DELAY, kind.retryDelay().toMillis());
        ObjectNode execution = config.putObject(IrFields.EXECUTION);
        ObjectNode marker = execution.putObject(IrFields.PROFILE);
        marker.put(IrFields.NAME, kind.irValue());
        marker.put(IrFields.VERSION, ProfileKind.VERSION);
        marker.put(IrFields.STRICT, kind.isStrict());
        writeExecution(execution, profile.execution());
    }

    private static void writeExecution(ObjectNode json, PageExecution execution) {
        execution.maxConcurrency().ifPresent(max -> json.put(IrFields.MAX_CONCURRENCY, max));
        execution.requestsPerSecond().ifPresent(rate -> json.put(IrFields.REQUESTS_PER_SECOND, rate));
        execution.retryScope().ifPresent(scope -> json.put(IrFields.RETRY_SCOPE, scope.irValue()));
        execution.checkpointEvery().ifPresent(pages -> json.put(IrFields.CHECKPOINT_EVERY, pages));
        execution.pageMaxRetries().ifPresent(retries -> json.put(IrFields.PAGE_MAX_RETRIES, retries));
        execution.pageRetryBackoff().ifPresent(backoff -> json.put(IrFields.PAGE_RETRY_BACKOFF, backoff.irValue()));
    }

    private static ObjectNode hookJson(Hook hook) {
        ObjectNode json = JSON.objectNode();
        json.put(IrFields.TYPE, hook.type());
        json.put(IrFields.URL, hook.url());
        json.put(IrFields.ENABLED, hook.enabled());
        if (!hook.extra().isEmpty()) {
            ObjectNode extra = json.putObject(IrFields.EXTRA);
            new TreeMap<>(hook.extra()).forEach(extra::put);
        }
        return json;
    }

    /**
     * The settings of a pipeline before its first node is added.
     */
    public static final class Builder {

        private static final DateTimeFormatter DEADLINE = DateTimeFormatter.ofPattern("HH:mm");

        private final String name;
        private String pipelineId = "";
        private String description = "";
        private String schedule = "";
        private String scheduleTimezone = "";
        private boolean catchUp;
        private Overlap overlap = Overlap.ALLOW;
        private String slaDeadline = "";
        private String slaTimezone = "";
        private List<String> tags = List.of();
        private final List<String> dependsOn = new ArrayList<>();
        private final List<Dependency> dependencyRules = new ArrayList<>();
        private Map<String, String> params = Map.of();
        private boolean enabled = true;
        private boolean webhook;
        private final Map<String, Hook> hooks = new LinkedHashMap<>();
        private TaskProject project;

        private Builder(String name) {
            this.name = Objects.requireNonNull(name, "name");
        }

        /**
         * Sets the pipeline's id. Without one, or with an empty one, the id is made from the name as the Python
         * SDK makes it: lowercase, spaces as hyphens, and only {@code a-z}, {@code 0-9} and single hyphens kept,
         * so {@code "Sales ETL"} is {@code "sales-etl"}.
         *
         * @param pipelineId the id, such as {@code "sales-etl"}
         * @return this builder
         * @throws NullPointerException if the id is {@code null}
         */
        public Builder pipelineId(String pipelineId) {
            this.pipelineId = Objects.requireNonNull(pipelineId, "pipelineId");
            return this;
        }

        /**
         * Sets the pipeline's description, empty unless set.
         *
         * @param description the description
         * @return this builder
         * @throws NullPointerException if the description is {@code null}
         */
        public Builder description(String description) {
            this.description = Objects.requireNonNull(description, "description");
            return this;
        }

        /**
         * Sets the pipeline's tags, none unless set.
         *
         * @param tags the tags, such as {@code "finance"}
         * @return this builder
         * @throws NullPointerException if a tag is {@code null}
         */
        public Builder tags(String... tags) {
            this.tags = List.of(tags);
            return this;
        }

        /**
         * Sets the pipeline's schedule, a cron expression the server runs it on; without one the pipeline runs
         * only when it is started.
         *
         * @param schedule the cron expression, such as {@code "0 * * * *"}
         * @return this builder
         * @throws NullPointerException if the schedule is {@code null}
         */
        public Builder schedule(String schedule) {
            this.schedule = Objects.requireNonNull(schedule, "schedule");
            return this;
        }

        /**
         * Sets the time zone the schedule is read in, the server's UTC unless set.
         *
         * @param zone the time zone, such as {@code ZoneId.of("Africa/Maputo")}
         * @return this builder
         * @throws IllegalArgumentException if the zone is not an IANA time zone, such as a fixed offset other than
         *         UTC
         * @throws NullPointerException if the zone is {@code null}
         */
        public Builder scheduleTimezone(ZoneId zone) {
            this.scheduleTimezone = TimeZones.irId("schedule time zone", Objects.requireNonNull(zone, "zone"));
            return this;
        }

        /**
         * Sets whether the server, after downtime, runs the pipeline once for every schedule interval it missed,
         * oldest first, in place of one run for the last one. Off unless set, and the server must support data
         * intervals.
         *
         * @param catchUp whether missed intervals are run
         * @return this builder
         */
        public Builder catchUp(boolean catchUp) {
            this.catchUp = catchUp;
            return this;
        }

        /**
         * Sets what a new run does while another run of this pipeline has not ended, {@link Overlap#ALLOW} unless set.
         * It applies to every way a run starts, such as the schedule, a webhook or another pipeline that ends. A run
         * that hangs holds up the runs that wait for it, so give the nodes of such a pipeline a timeout.
         *
         * <p>{@link Overlap#WAIT} and {@link Overlap#SKIP} need a server v0.37.0 or newer: an older one refuses the
         * pipeline.
         *
         * @param overlap what a new run does
         * @return this builder
         * @throws NullPointerException if the value is {@code null}
         */
        public Builder overlap(Overlap overlap) {
            this.overlap = Objects.requireNonNull(overlap, "overlap");
            return this;
        }

        /**
         * Sets the time of day, in UTC, by which a run of the pipeline must finish.
         *
         * @param deadline the time, in whole minutes, such as {@code LocalTime.of(7, 30)}
         * @return this builder
         * @throws IllegalArgumentException if the time has seconds
         * @throws NullPointerException if the time is {@code null}
         */
        public Builder sla(LocalTime deadline) {
            return sla(deadline, ZoneOffset.UTC);
        }

        /**
         * Sets the time of day by which a run of the pipeline must finish.
         *
         * @param deadline the time, in whole minutes, such as {@code LocalTime.of(7, 30)}
         * @param zone the time zone the time is read in, such as {@code ZoneId.of("Africa/Maputo")}
         * @return this builder
         * @throws IllegalArgumentException if the time has seconds, or the zone is not an IANA time zone, such as
         *         a fixed offset other than UTC
         * @throws NullPointerException if a value is {@code null}
         */
        public Builder sla(LocalTime deadline, ZoneId zone) {
            Objects.requireNonNull(deadline, "deadline");
            if (deadline.getSecond() != 0 || deadline.getNano() != 0) {
                throw new IllegalArgumentException("SLA deadline " + deadline
                        + " has seconds; the server takes hours and minutes");
            }
            this.slaTimezone = TimeZones.irId("SLA time zone", Objects.requireNonNull(zone, "zone"));
            this.slaDeadline = DEADLINE.format(deadline);
            return this;
        }

        /**
         * Adds pipelines that hold this one back: a run is blocked, and does not start, unless the last run of each of
         * them succeeded. {@link #dependsOn(Dependency...)} says more, such as how long ago that may have been.
         *
         * <p>Each must be in the same workspace, and on the server before this pipeline. A server older than 0.32.0
         * accepts only the id the server gave a pipeline, which is in the pipeline's URL, and refuses its
         * {@code pipeline_id} with "dependency pipeline not found". Later ones accept both.
         *
         * @param pipelineIds the pipelines' ids, such as {@code "upstream-etl"}
         * @return this builder
         * @throws IllegalArgumentException if an id is empty
         * @throws NullPointerException if an id is {@code null}
         */
        public Builder dependsOn(String... pipelineIds) {
            List<String> ids = List.of(pipelineIds);
            ids.forEach(Dependency::requirePipelineId);
            this.dependsOn.addAll(ids);
            return this;
        }

        /**
         * Adds pipelines built here that hold this one back, by their ids, as {@link #dependsOn(String...)} does. Each
         * is deployed on its own.
         *
         * @param pipelines the pipelines
         * @return this builder
         * @throws IllegalArgumentException if a pipeline's id is empty
         * @throws NullPointerException if a pipeline is {@code null}
         */
        public Builder dependsOn(Pipeline... pipelines) {
            return dependsOn(Arrays.stream(pipelines).map(Pipeline::pipelineId).toArray(String[]::new));
        }

        /**
         * Adds pipelines that hold this one back or start it, as each dependency says.
         *
         * @param dependencies the dependencies, such as {@code Dependency.trigger("orders")}
         * @return this builder
         * @throws NullPointerException if a dependency is {@code null}
         */
        public Builder dependsOn(Dependency... dependencies) {
            this.dependencyRules.addAll(List.of(dependencies));
            return this;
        }

        /**
         * Sets the default values of the pipeline's parameters, in place of any set before; none unless set. A node
         * reads one as {@code ${param.region}}, and a value given when a run is started takes the place of the default.
         * They are not the parameters of a {@code @Task} method, which the pipeline declares on its own.
         *
         * <p>The server keeps each one as text: a {@link String} as it is, and any other value as the Python SDK writes
         * it, in JSON, such as {@code 20261014} as {@code "20261014"} and {@code true} as {@code "true"}. The keys of a
         * {@link Map} are sorted.
         *
         * @param params the values by name, each {@code null}, a {@link String}, a {@link Boolean}, an
         *        {@link Integer}, a {@link Long}, a {@link java.math.BigInteger}, a finite {@link Double}, a
         *        {@link List} or a {@link Map} with {@link String} keys
         * @return this builder
         * @throws PipelineException if a value has no JSON form
         * @throws NullPointerException if the parameters are, or a name is, {@code null}
         */
        public Builder params(Map<String, ?> params) {
            this.params = TextParams.of(params);
            return this;
        }

        /**
         * Sets whether the pipeline is enabled, on unless set. The server does not run a pipeline that is not enabled on
         * its schedule, nor when a pipeline it depends on ends unless {@link Dependency#whenPaused(boolean)} says so. It
         * still runs when it is started by hand, by its webhook or by a {@code call}. Each deploy sets this again, also
         * when someone changed it on the server.
         *
         * @param enabled whether the pipeline is enabled
         * @return this builder
         */
        public Builder enabled(boolean enabled) {
            this.enabled = enabled;
            return this;
        }

        /**
         * Sets whether the pipeline can be started by a webhook, whose token the server makes when it creates the
         * pipeline. Off unless set.
         *
         * @param webhook whether the pipeline has a webhook
         * @return this builder
         */
        public Builder webhook(boolean webhook) {
            this.webhook = webhook;
            return this;
        }

        /**
         * Sets the hook the server calls when a run starts.
         *
         * @param hook the hook
         * @return this builder
         * @throws NullPointerException if the hook is {@code null}
         */
        public Builder onStart(Hook hook) {
            return hook(IrFields.ON_START, hook);
        }

        /**
         * Sets the URL the server posts to when a run starts, as {@link Hook#webhook(String)}.
         *
         * @param url the URL, such as {@code "https://hooks.example/runs"}
         * @return this builder
         * @throws IllegalArgumentException if the URL is empty
         * @throws NullPointerException if the URL is {@code null}
         */
        public Builder onStart(String url) {
            return onStart(Hook.webhook(url));
        }

        /**
         * Sets the hook the server calls when a run succeeds.
         *
         * @param hook the hook
         * @return this builder
         * @throws NullPointerException if the hook is {@code null}
         */
        public Builder onSuccess(Hook hook) {
            return hook(IrFields.ON_SUCCESS, hook);
        }

        /**
         * Sets the URL the server posts to when a run succeeds, as {@link Hook#webhook(String)}.
         *
         * @param url the URL, such as {@code "https://hooks.example/runs"}
         * @return this builder
         * @throws IllegalArgumentException if the URL is empty
         * @throws NullPointerException if the URL is {@code null}
         */
        public Builder onSuccess(String url) {
            return onSuccess(Hook.webhook(url));
        }

        /**
         * Sets the hook the server calls when a run fails.
         *
         * @param hook the hook
         * @return this builder
         * @throws NullPointerException if the hook is {@code null}
         */
        public Builder onFailure(Hook hook) {
            return hook(IrFields.ON_FAILURE, hook);
        }

        /**
         * Sets the URL the server posts to when a run fails, as {@link Hook#webhook(String)}.
         *
         * @param url the URL, such as {@code "https://hooks.example/oncall"}
         * @return this builder
         * @throws IllegalArgumentException if the URL is empty
         * @throws NullPointerException if the URL is {@code null}
         */
        public Builder onFailure(String url) {
            return onFailure(Hook.webhook(url));
        }

        /**
         * Sets the hook the server calls when a node fails after its retries, unless the run was cancelled. The run
         * then fails too, and calls the hook of {@link #onFailure(Hook)}. A server older than 0.20.0 never calls it.
         *
         * @param hook the hook
         * @return this builder
         * @throws NullPointerException if the hook is {@code null}
         */
        public Builder onNodeFailure(Hook hook) {
            return hook(IrFields.ON_NODE_FAILURE, hook);
        }

        /**
         * Sets the URL the server posts to when a node fails after its retries, as {@link Hook#webhook(String)}.
         *
         * @param url the URL, such as {@code "https://hooks.example/node"}
         * @return this builder
         * @throws IllegalArgumentException if the URL is empty
         * @throws NullPointerException if the URL is {@code null}
         */
        public Builder onNodeFailure(String url) {
            return onNodeFailure(Hook.webhook(url));
        }

        /**
         * Sets the compiled project whose {@code @Task} methods the pipeline's {@code task} nodes run.
         *
         * @param project the project
         * @return this builder
         * @throws NullPointerException if the project is {@code null}
         */
        public Builder project(TaskProject project) {
            this.project = Objects.requireNonNull(project, "project");
            return this;
        }

        /**
         * Creates the pipeline, with no nodes yet.
         *
         * @return the pipeline
         * @throws PipelineException if the pipeline catches up but has no schedule, depends on itself, which the server
         *         refuses, or depends on another pipeline more than once, of which the server uses only one
         */
        public Pipeline build() {
            if (catchUp && schedule.isEmpty()) {
                throw new PipelineException("pipeline " + name + " catches up but has no schedule; catch-up runs"
                        + " the schedule intervals the server missed, so give it a schedule");
            }
            Pipeline pipeline = new Pipeline(this);
            DependencyRules.requireOnePerPipeline(name, pipeline.pipelineId, dependsOn, dependencyRules);
            return pipeline;
        }

        private Builder hook(String event, Hook hook) {
            hooks.put(event, Objects.requireNonNull(hook, "hook"));
            return this;
        }
    }

    private record Graph(Map<String, Node> nodes, List<Edge> edges, Map<String, Integer> counters,
            Map<String, JsonNode> parameters, Map<String, TaskBundle> bundles, Map<String, DatasetSchema> schemas,
            Map<String, String> conditions, Map<String, String> enclosingGroups, Map<String, Collect> collects) {
    }

    private record Node(String id, String type, String name, ObjectNode config, List<String> capabilities,
            boolean runsWithoutInput, JsonNode nodeInterface) {

        boolean isSource() {
            return Capabilities.isSource(type, capabilities);
        }

        boolean standsAlone() {
            return NEED_NO_EDGE.contains(type) || runsWithoutInput && !Capabilities.isBrokolis(type);
        }

        boolean takesNoEdgeFrom(NodeRef from) {
            return isSource() && !MapRules.over(config).contains(from.nodeId());
        }

        ObjectNode toJson() {
            ObjectNode node = JSON.objectNode();
            node.put(IrFields.ID, id);
            node.put(IrFields.TYPE, type);
            node.put(IrFields.NAME, name);
            node.set(IrFields.CONFIG, config.deepCopy());
            ArrayNode capabilityList = node.putArray(IrFields.CAPABILITIES);
            capabilities.forEach(capabilityList::add);
            if (nodeInterface != null) {
                node.set(IrFields.INTERFACE, nodeInterface.deepCopy());
            }
            return node;
        }
    }
}
