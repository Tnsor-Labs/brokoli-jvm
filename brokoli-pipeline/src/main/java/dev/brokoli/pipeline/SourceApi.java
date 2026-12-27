package dev.brokoli.pipeline;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The options of a {@code source_api} node, which reads the records an HTTP endpoint returns as a dataset. Start
 * from {@link #options()} and change what differs:
 *
 * <pre>{@code
 * SourceApi.options()
 *         .url("https://api.example.com/items")
 *         .params(Map.of("status", "active"))
 *         .records("data.items")
 *         .timeout(Duration.ofSeconds(30))
 * }</pre>
 *
 * <p>The node writes {@code "response": "dataset"}: the body is, or holds at {@link #records()}, the list of
 * records. Without a records path, the server finds the records in the body itself. To read one value from the body
 * start from {@link #scalar(String)}, and to store the body as a file from {@link #artifact()}.
 *
 * @param url the URL the request goes to, empty unless set; the server refuses a {@code source_api} without one
 * @param method the request's HTTP method, {@code "GET"} unless set
 * @param headers the request's headers, none unless set
 * @param params the query parameters the server adds to the URL, none unless set
 * @param body the request's body, if set: a {@code String}, a {@code Boolean}, an {@code Integer}, a {@code Long}, a
 *        {@code BigInteger}, a finite {@code Double}, a {@code List}, or a {@code Map} with {@code String} keys,
 *        whose values may also be {@code null}
 * @param connId the connection whose base URL and credentials the request uses, if set
 * @param records the dot path to the list of records in the body, such as {@code "data.items"}, if set
 * @param sourceType the fetcher the server reads the endpoint with, {@code "rest"} on the server unless set; the
 *        server refuses a name it has no fetcher for
 * @param schema the columns of the records, if declared
 * @param pagination how the node reads the endpoint page by page, if set
 * @param profile the named set of values for how the node runs its requests, if set
 * @param map the collection the node runs once per item of, if set
 * @param node the options every node has
 */
public record SourceApi(String url, String method, Map<String, String> headers, Map<String, String> params,
        Optional<Object> body, Optional<String> connId, Optional<String> records, Optional<String> sourceType,
        Optional<DatasetSchema> schema, Optional<Pagination> pagination, Optional<ExecutionProfile> profile,
        Optional<NodeMap> map, NodeOptions node)
        implements ApiRequest, WithPool<SourceApi> {

    private static final String GET = "GET";

    /**
     * Creates the options, with a copy of the headers and the query parameters.
     *
     * @param url the URL
     * @param method the HTTP method
     * @param headers the headers
     * @param params the query parameters
     * @param body the body, if set
     * @param connId the connection, if set
     * @param records the records path, if set
     * @param sourceType the fetcher, if set
     * @param schema the columns of the records, if declared
     * @param pagination the pagination, if set
     * @param profile the execution profile, if set
     * @param map the collection the node runs once per item of, if set
     * @param node the options every node has
     * @throws NullPointerException if a value, or a name or value in the headers or the query parameters, is
     *         {@code null}
     */
    public SourceApi {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(method, "method");
        headers = Map.copyOf(headers);
        params = Map.copyOf(params);
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(connId, "connId");
        Objects.requireNonNull(records, "records");
        Objects.requireNonNull(sourceType, "sourceType");
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(pagination, "pagination");
        Objects.requireNonNull(profile, "profile");
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(node, "node");
    }

    /**
     * The default options: no URL, {@code GET}, no headers, query parameters, body, connection, records path,
     * fetcher, schema, pagination, profile or map, and {@link NodeOptions#defaults()}.
     *
     * @return the default options
     */
    public static SourceApi options() {
        return new SourceApi("", GET, Map.of(), Map.of(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                NodeOptions.defaults());
    }

    /**
     * The options of a node that reads one value from the body instead of a dataset, with the defaults of
     * {@link #options()}.
     *
     * @param valuePath the dot path to the value, such as {@code "meta.total"}
     * @return the options, such as {@code SourceApi.scalar("meta.total").url("https://api.example.com/items")}
     * @throws NullPointerException if the path is {@code null}
     */
    public static SourceApiScalar scalar(String valuePath) {
        return scalar(Optional.of(Objects.requireNonNull(valuePath, "valuePath")));
    }

    /**
     * The options of a node that reads the whole body as one value, for an endpoint that returns only the value, such
     * as {@code 42}, with the defaults of {@link #options()}.
     *
     * @return the options, such as {@code SourceApi.scalar().url("https://api.example.com/items/count")}
     */
    public static SourceApiScalar scalar() {
        return scalar(Optional.empty());
    }

    /**
     * The options of a node that stores the body as a file instead of reading a dataset, with the defaults of
     * {@link #options()}.
     *
     * @return the options, such as {@code SourceApi.artifact().url("https://example.com/logo.png")}
     */
    public static SourceApiArtifact artifact() {
        return new SourceApiArtifact("", GET, Map.of(), Map.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), NodeOptions.defaults());
    }

    /**
     * These options with another URL.
     *
     * @param url the URL, such as {@code "https://api.example.com/items"}, or a path such as {@code "/items"}
     *        added to the connection's base URL
     * @return the new options
     */
    public SourceApi url(String url) {
        return new SourceApi(url, method, headers, params, body, connId, records, sourceType, schema, pagination,
                profile, map, node);
    }

    /**
     * These options with another HTTP method.
     *
     * @param method the method, such as {@code "POST"}
     * @return the new options
     */
    public SourceApi method(String method) {
        return new SourceApi(url, method, headers, params, body, connId, records, sourceType, schema, pagination,
                profile, map, node);
    }

    /**
     * These options with other headers.
     *
     * @param headers the headers by name, such as {@code Map.of("Accept", "application/json")}
     * @return the new options
     */
    public SourceApi headers(Map<String, String> headers) {
        return new SourceApi(url, method, headers, params, body, connId, records, sourceType, schema, pagination,
                profile, map, node);
    }

    /**
     * These options with other query parameters.
     *
     * @param params the query parameters by name, such as {@code Map.of("status", "active")}
     * @return the new options
     */
    public SourceApi params(Map<String, String> params) {
        return new SourceApi(url, method, headers, params, body, connId, records, sourceType, schema, pagination,
                profile, map, node);
    }

    /**
     * These options with a request body, written as JSON.
     *
     * @param body the body, such as {@code Map.of("query", "{ items { id } }")}
     * @return the new options
     */
    public SourceApi body(Object body) {
        return new SourceApi(url, method, headers, params, Optional.of(Objects.requireNonNull(body, "body")), connId,
                records, sourceType, schema, pagination, profile, map, node);
    }

    /**
     * These options with the connection whose base URL and credentials the request uses.
     *
     * @param connId the connection's id, such as {@code "items_api"}
     * @return the new options
     */
    public SourceApi connId(String connId) {
        return new SourceApi(url, method, headers, params, body, Optional.of(Objects.requireNonNull(connId,
                "connId")), records, sourceType, schema, pagination, profile, map, node);
    }

    /**
     * These options with the dot path to the list of records in the body.
     *
     * @param records the path, such as {@code "results"} or {@code "data.items"}
     * @return the new options
     */
    public SourceApi records(String records) {
        return new SourceApi(url, method, headers, params, body, connId, Optional.of(Objects.requireNonNull(records,
                "records")), sourceType, schema, pagination, profile, map, node);
    }

    /**
     * These options with the fetcher the server reads the endpoint with. Any name is written, since only the server
     * knows its fetchers. It refuses a name it has none for when the pipeline is saved, and the error lists the names
     * it takes. A server 0.34.1 takes only {@code "rest"}.
     *
     * @param sourceType the fetcher's name, such as {@code "rest"}
     * @return the new options
     */
    public SourceApi sourceType(String sourceType) {
        return new SourceApi(url, method, headers, params, body, connId, records,
                Optional.of(Objects.requireNonNull(sourceType, "sourceType")), schema, pagination, profile, map,
                node);
    }

    /**
     * These options with the columns of the records the endpoint returns. A {@code join} of two nodes that declare
     * a schema writes the schema of its output.
     *
     * @param schema the columns, such as {@code DatasetSchema.of(Column.of("id", DataType.int64())).closed()}
     * @return the new options
     */
    public SourceApi schema(DatasetSchema schema) {
        return new SourceApi(url, method, headers, params, body, connId, records, sourceType,
                Optional.of(Objects.requireNonNull(schema, "schema")), pagination, profile, map, node);
    }

    /**
     * These options with a pagination, which reads the endpoint page by page and adds the records of every page to
     * the dataset.
     *
     * @param pagination the pagination, such as {@code Pagination.offset(100)}
     * @return the new options
     * @throws NullPointerException if the pagination is {@code null}
     */
    public SourceApi pagination(Pagination pagination) {
        return new SourceApi(url, method, headers, params, body, connId, records, sourceType, schema,
                Optional.of(Objects.requireNonNull(pagination, "pagination")), profile, map, node);
    }

    /**
     * These options with a named set of values for how the node runs its requests. A value set on the node, such as
     * its retries or its timeout, or on the pagination's execution wins over the profile's.
     *
     * <p>The node cannot run once per item as well, because every profile checkpoints, and
     * {@link ExecutionProfile#strict()} needs a pagination.
     *
     * @param profile the profile, such as {@code ExecutionProfile.publicApiSafe()}
     * @return the new options
     * @throws NullPointerException if the profile is {@code null}
     */
    public SourceApi profile(ExecutionProfile profile) {
        return new SourceApi(url, method, headers, params, body, connId, records, sourceType, schema, pagination,
                Optional.of(Objects.requireNonNull(profile, "profile")), map, node);
    }

    /**
     * These options with the collection the node runs once per item of, instead of once over its whole input, as
     * {@link NodeMap} says.
     *
     * @param map the collection and how its items run, such as {@code NodeMap.over(customers).key("id")}
     * @return the new options
     */
    public SourceApi map(NodeMap map) {
        return new SourceApi(url, method, headers, params, body, connId, records, sourceType, schema, pagination,
                profile, Optional.of(Objects.requireNonNull(map, "map")), node);
    }

    /**
     * These options with other options every node has.
     *
     * @param node the options every node has
     * @return the new options
     */
    @Override
    public SourceApi node(NodeOptions node) {
        return new SourceApi(url, method, headers, params, body, connId, records, sourceType, schema, pagination,
                profile, map, node);
    }

    private static SourceApiScalar scalar(Optional<String> valuePath) {
        return new SourceApiScalar(valuePath, "", GET, Map.of(), Map.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), NodeOptions.defaults());
    }
}
