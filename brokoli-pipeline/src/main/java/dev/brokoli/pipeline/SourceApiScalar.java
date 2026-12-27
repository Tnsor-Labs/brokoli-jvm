package dev.brokoli.pipeline;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The options of a {@code source_api} node that reads one value from the body an HTTP endpoint returns, such as a
 * count. Start from {@link SourceApi#scalar(String)} and change what differs:
 *
 * <pre>{@code
 * SourceApi.scalar("meta.total")
 *         .url("https://api.example.com/items")
 *         .params(Map.of("status", "active"))
 * }</pre>
 *
 * <p>The node writes {@code "response": "scalar"}. Its output is a dataset with one row and one column,
 * {@code value}. The value can be any JSON value, {@code null} and an object among them. A run fails when the body is
 * not JSON, or has nothing at the path.
 *
 * <p>One request reads the value, so there are no pages, records or schema, and no {@link ExecutionProfile}, whose
 * values are for pages but for the timeout and the retries, which can be set here.
 *
 * @param valuePath the dot path to the value in the body, such as {@code "meta.total"}, if set; without one, the
 *        value is the whole body
 * @param url the URL the request goes to, empty unless set; the server refuses a {@code source_api} without one
 * @param method the request's HTTP method, {@code "GET"} unless set
 * @param headers the request's headers, none unless set
 * @param params the query parameters the server adds to the URL, none unless set
 * @param body the request's body, if set, with the values the body of a {@link SourceApi} can have
 * @param connId the connection whose base URL and credentials the request uses, if set
 * @param sourceType the fetcher the server reads the endpoint with, {@code "rest"} on the server unless set; the
 *        server refuses a name it has no fetcher for
 * @param map the collection the node runs once per item of, if set
 * @param node the options every node has
 */
public record SourceApiScalar(Optional<String> valuePath, String url, String method, Map<String, String> headers,
        Map<String, String> params, Optional<Object> body, Optional<String> connId, Optional<String> sourceType,
        Optional<NodeMap> map, NodeOptions node)
        implements ApiRequest, WithPool<SourceApiScalar> {

    /**
     * Creates the options, with a copy of the headers and the query parameters.
     *
     * @param valuePath the path to the value, if set
     * @param url the URL
     * @param method the HTTP method
     * @param headers the headers
     * @param params the query parameters
     * @param body the body, if set
     * @param connId the connection, if set
     * @param sourceType the fetcher, if set
     * @param map the collection the node runs once per item of, if set
     * @param node the options every node has
     * @throws NullPointerException if a value, or a name or value in the headers or the query parameters, is
     *         {@code null}
     */
    public SourceApiScalar {
        Objects.requireNonNull(valuePath, "valuePath");
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(method, "method");
        headers = Map.copyOf(headers);
        params = Map.copyOf(params);
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(connId, "connId");
        Objects.requireNonNull(sourceType, "sourceType");
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(node, "node");
    }

    /**
     * These options with another URL.
     *
     * @param url the URL, such as {@code "https://api.example.com/items"}, or a path such as {@code "/items"}
     *        added to the connection's base URL
     * @return the new options
     */
    public SourceApiScalar url(String url) {
        return new SourceApiScalar(valuePath, url, method, headers, params, body, connId, sourceType, map, node);
    }

    /**
     * These options with another HTTP method.
     *
     * @param method the method, such as {@code "POST"}
     * @return the new options
     */
    public SourceApiScalar method(String method) {
        return new SourceApiScalar(valuePath, url, method, headers, params, body, connId, sourceType, map, node);
    }

    /**
     * These options with other headers.
     *
     * @param headers the headers by name, such as {@code Map.of("Accept", "application/json")}
     * @return the new options
     */
    public SourceApiScalar headers(Map<String, String> headers) {
        return new SourceApiScalar(valuePath, url, method, headers, params, body, connId, sourceType, map, node);
    }

    /**
     * These options with other query parameters.
     *
     * @param params the query parameters by name, such as {@code Map.of("status", "active")}
     * @return the new options
     */
    public SourceApiScalar params(Map<String, String> params) {
        return new SourceApiScalar(valuePath, url, method, headers, params, body, connId, sourceType, map, node);
    }

    /**
     * These options with a request body, written as JSON.
     *
     * @param body the body, such as {@code Map.of("query", "{ items { id } }")}
     * @return the new options
     */
    public SourceApiScalar body(Object body) {
        return new SourceApiScalar(valuePath, url, method, headers, params,
                Optional.of(Objects.requireNonNull(body, "body")), connId, sourceType, map, node);
    }

    /**
     * These options with the connection whose base URL and credentials the request uses.
     *
     * @param connId the connection's id, such as {@code "items_api"}
     * @return the new options
     */
    public SourceApiScalar connId(String connId) {
        return new SourceApiScalar(valuePath, url, method, headers, params, body,
                Optional.of(Objects.requireNonNull(connId, "connId")), sourceType, map, node);
    }

    /**
     * These options with the fetcher the server reads the endpoint with, as {@link SourceApi#sourceType(String)} says.
     *
     * @param sourceType the fetcher's name, such as {@code "rest"}
     * @return the new options
     */
    public SourceApiScalar sourceType(String sourceType) {
        return new SourceApiScalar(valuePath, url, method, headers, params, body, connId,
                Optional.of(Objects.requireNonNull(sourceType, "sourceType")), map, node);
    }

    /**
     * These options with the collection the node runs once per item of, as {@link NodeMap} says. The output then has
     * one row per item.
     *
     * @param map the collection and how its items run, such as {@code NodeMap.over(customers).key("id")}
     * @return the new options
     */
    public SourceApiScalar map(NodeMap map) {
        return new SourceApiScalar(valuePath, url, method, headers, params, body, connId, sourceType,
                Optional.of(Objects.requireNonNull(map, "map")), node);
    }

    /**
     * These options with other options every node has.
     *
     * @param node the options every node has
     * @return the new options
     */
    @Override
    public SourceApiScalar node(NodeOptions node) {
        return new SourceApiScalar(valuePath, url, method, headers, params, body, connId, sourceType, map, node);
    }
}
