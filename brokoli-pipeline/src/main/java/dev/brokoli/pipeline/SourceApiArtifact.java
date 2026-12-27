package dev.brokoli.pipeline;

import java.util.Map;
import java.util.Objects;
import java.util.Optional;

/**
 * The options of a {@code source_api} node that stores the body an HTTP endpoint returns as a file, whatever is in it.
 * Start from {@link SourceApi#artifact()} and change what differs:
 *
 * <pre>{@code
 * SourceApi.artifact().url("https://example.com/logo.png")
 * }</pre>
 *
 * <p>The node writes {@code "response": "artifact"}. Its output is a dataset with one row that says where the file is
 * and what it is, in the columns {@code uri}, {@code media_type}, {@code size_bytes} and {@code checksum}. The media
 * type is the one the endpoint gives.
 *
 * <p>One request reads the file, so there are no pages, records or schema, and no {@link ExecutionProfile}, whose
 * values are for pages but for the timeout and the retries, which can be set here. The node cannot run once per item,
 * because the server cannot combine the files of the items.
 *
 * @param url the URL the request goes to, empty unless set; the server refuses a {@code source_api} without one
 * @param method the request's HTTP method, {@code "GET"} unless set
 * @param headers the request's headers, none unless set
 * @param params the query parameters the server adds to the URL, none unless set
 * @param body the request's body, if set, with the values the body of a {@link SourceApi} can have
 * @param connId the connection whose base URL and credentials the request uses, if set
 * @param sourceType the fetcher the server reads the endpoint with, {@code "rest"} on the server unless set; the
 *        server refuses a name it has no fetcher for
 * @param node the options every node has
 */
public record SourceApiArtifact(String url, String method, Map<String, String> headers, Map<String, String> params,
        Optional<Object> body, Optional<String> connId, Optional<String> sourceType, NodeOptions node)
        implements ApiRequest, WithPool<SourceApiArtifact> {

    /**
     * Creates the options, with a copy of the headers and the query parameters.
     *
     * @param url the URL
     * @param method the HTTP method
     * @param headers the headers
     * @param params the query parameters
     * @param body the body, if set
     * @param connId the connection, if set
     * @param sourceType the fetcher, if set
     * @param node the options every node has
     * @throws NullPointerException if a value, or a name or value in the headers or the query parameters, is
     *         {@code null}
     */
    public SourceApiArtifact {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(method, "method");
        headers = Map.copyOf(headers);
        params = Map.copyOf(params);
        Objects.requireNonNull(body, "body");
        Objects.requireNonNull(connId, "connId");
        Objects.requireNonNull(sourceType, "sourceType");
        Objects.requireNonNull(node, "node");
    }

    /**
     * These options with another URL.
     *
     * @param url the URL, such as {@code "https://api.example.com/items"}, or a path such as {@code "/items"}
     *        added to the connection's base URL
     * @return the new options
     */
    public SourceApiArtifact url(String url) {
        return new SourceApiArtifact(url, method, headers, params, body, connId, sourceType, node);
    }

    /**
     * These options with another HTTP method.
     *
     * @param method the method, such as {@code "POST"}
     * @return the new options
     */
    public SourceApiArtifact method(String method) {
        return new SourceApiArtifact(url, method, headers, params, body, connId, sourceType, node);
    }

    /**
     * These options with other headers.
     *
     * @param headers the headers by name, such as {@code Map.of("Accept", "application/json")}
     * @return the new options
     */
    public SourceApiArtifact headers(Map<String, String> headers) {
        return new SourceApiArtifact(url, method, headers, params, body, connId, sourceType, node);
    }

    /**
     * These options with other query parameters.
     *
     * @param params the query parameters by name, such as {@code Map.of("status", "active")}
     * @return the new options
     */
    public SourceApiArtifact params(Map<String, String> params) {
        return new SourceApiArtifact(url, method, headers, params, body, connId, sourceType, node);
    }

    /**
     * These options with a request body, written as JSON.
     *
     * @param body the body, such as {@code Map.of("query", "{ items { id } }")}
     * @return the new options
     */
    public SourceApiArtifact body(Object body) {
        return new SourceApiArtifact(url, method, headers, params, Optional.of(Objects.requireNonNull(body, "body")),
                connId, sourceType, node);
    }

    /**
     * These options with the connection whose base URL and credentials the request uses.
     *
     * @param connId the connection's id, such as {@code "items_api"}
     * @return the new options
     */
    public SourceApiArtifact connId(String connId) {
        return new SourceApiArtifact(url, method, headers, params, body,
                Optional.of(Objects.requireNonNull(connId, "connId")), sourceType, node);
    }

    /**
     * These options with the fetcher the server reads the endpoint with, as {@link SourceApi#sourceType(String)} says.
     *
     * @param sourceType the fetcher's name, such as {@code "rest"}
     * @return the new options
     */
    public SourceApiArtifact sourceType(String sourceType) {
        return new SourceApiArtifact(url, method, headers, params, body, connId,
                Optional.of(Objects.requireNonNull(sourceType, "sourceType")), node);
    }

    /**
     * These options with other options every node has.
     *
     * @param node the options every node has
     * @return the new options
     */
    @Override
    public SourceApiArtifact node(NodeOptions node) {
        return new SourceApiArtifact(url, method, headers, params, body, connId, sourceType, node);
    }
}
