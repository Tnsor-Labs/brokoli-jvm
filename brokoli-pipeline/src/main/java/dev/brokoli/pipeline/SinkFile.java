package dev.brokoli.pipeline;

import java.util.Objects;
import java.util.Optional;

/**
 * The options of a {@code sink_file} node, which writes its input to a CSV, JSON or SQL file. Start from
 * {@link #options()} and change what differs:
 *
 * <pre>{@code
 * SinkFile.options().path("/data/out.json").format("json")
 * SinkFile.options().path("orders/${item.region}.csv").map(NodeMap.over(orders).groupBy("region"))
 * }</pre>
 *
 * @param path the file to write, empty unless set; the server refuses a {@code sink_file} without one
 * @param format the file's format, {@code "csv"}, {@code "json"} or {@code "sql"}, {@code "csv"} unless set; the
 *        server refuses any other format, and one older than 0.31.0 writes it as JSON
 * @param compress the file's compression, {@code "gzip"}, if set; the server refuses any other compression, and one
 *        older than 0.31.0 does not read it and writes the file uncompressed
 * @param connId the connection the file is written through, such as an object store, if set
 * @param map the collection the node writes one file per item of, if set
 * @param node the options every node has
 */
public record SinkFile(String path, String format, Optional<String> compress, Optional<String> connId,
        Optional<NodeMap> map, NodeOptions node) implements WithPool<SinkFile> {

    private static final String CSV = "csv";

    /**
     * Creates the options.
     *
     * @param path the file to write
     * @param format the file's format
     * @param compress the file's compression, if set
     * @param connId the connection, if set
     * @param map the collection the node writes one file per item of, if set
     * @param node the options every node has
     * @throws NullPointerException if a value is {@code null}
     */
    public SinkFile {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(compress, "compress");
        Objects.requireNonNull(connId, "connId");
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(node, "node");
    }

    /**
     * The default options: no path, the {@code "csv"} format, no compression, connection or map, and
     * {@link NodeOptions#defaults()}.
     *
     * @return the default options
     */
    public static SinkFile options() {
        return new SinkFile("", CSV, Optional.empty(), Optional.empty(), Optional.empty(), NodeOptions.defaults());
    }

    /**
     * These options with another file to write.
     *
     * @param path the file to write, such as {@code "/data/out.csv"}
     * @return the new options
     */
    public SinkFile path(String path) {
        return new SinkFile(path, format, compress, connId, map, node);
    }

    /**
     * These options with another format.
     *
     * @param format the file's format, {@code "csv"}, {@code "json"} or {@code "sql"}; the server refuses any
     *        other format, and one older than 0.31.0 writes it as JSON
     * @return the new options
     */
    public SinkFile format(String format) {
        return new SinkFile(path, format, compress, connId, map, node);
    }

    /**
     * These options with the file's compression. The server writes to the path as it is given, so a compressed file is
     * best named for it, such as {@code "/data/out.csv.gz"}.
     *
     * @param compress the compression, {@code "gzip"}; the server refuses any other compression, and one older than
     *        0.31.0 does not read it and writes the file uncompressed
     * @return the new options
     */
    public SinkFile compress(String compress) {
        return new SinkFile(path, format, Optional.of(Objects.requireNonNull(compress, "compress")), connId, map,
                node);
    }

    /**
     * These options with the connection the file is written through.
     *
     * @param connId the connection's id, such as {@code "lake"}
     * @return the new options
     */
    public SinkFile connId(String connId) {
        return new SinkFile(path, format, compress, Optional.of(Objects.requireNonNull(connId, "connId")), map,
                node);
    }

    /**
     * These options with a file per item of a collection, whose rows are the node's input. The path reads the item's
     * columns as {@code ${item.region}}, and {@link Pipeline#sinkFile(String, SinkFile)} refuses a path that does not,
     * or such a reference in any other option. The node fails when two items have the same path, or a value has a
     * slash.
     *
     * @param map the collection, such as {@code NodeMap.over(orders).groupBy("region")}
     * @return the new options
     */
    public SinkFile map(NodeMap map) {
        return new SinkFile(path, format, compress, connId, Optional.of(Objects.requireNonNull(map, "map")), node);
    }

    /**
     * These options with other options every node has.
     *
     * @param node the options every node has
     * @return the new options
     */
    @Override
    public SinkFile node(NodeOptions node) {
        return new SinkFile(path, format, compress, connId, map, node);
    }
}
