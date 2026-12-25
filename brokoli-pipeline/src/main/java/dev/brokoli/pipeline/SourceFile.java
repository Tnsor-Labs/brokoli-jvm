package dev.brokoli.pipeline;

import java.util.Objects;
import java.util.Optional;

/**
 * The options of a {@code source_file} node, which reads a CSV, JSON, Excel or XML file. Start from
 * {@link #options()} and change what differs:
 *
 * <pre>{@code
 * SourceFile.options().path("/data/sales.csv").format("csv").retries(3).timeout(Duration.ofMinutes(1))
 * SourceFile.options().path("inbound/orders_*.csv").pick(FilePick.NEWEST).afterRead(AfterRead.moveTo("archive/"))
 * }</pre>
 *
 * @param path the file to read, empty unless set; the server refuses a {@code source_file} without one
 * @param format the file's format, such as {@code "csv"} or {@code "json"}, {@code "csv"} unless set
 * @param connId the connection the file is read through, such as an object store, if set
 * @param schema the columns of the rows the file holds, if declared
 * @param pick which of the files the path matches is read, if set; without it, the path is one file's name
 * @param afterRead what happens to the file once every node of the run has succeeded, if set; without it, the file
 *        stays where it is
 * @param node the options every node has
 */
public record SourceFile(String path, String format, Optional<String> connId, Optional<DatasetSchema> schema,
        Optional<FilePick> pick, Optional<AfterRead> afterRead, NodeOptions node) implements WithPool<SourceFile> {

    private static final String CSV = "csv";

    /**
     * Creates the options.
     *
     * @param path the file to read
     * @param format the file's format
     * @param connId the connection, if set
     * @param schema the columns of the rows, if declared
     * @param pick which of the files the path matches is read, if set
     * @param afterRead what happens to the file after the run, if set
     * @param node the options every node has
     * @throws NullPointerException if a value is {@code null}
     */
    public SourceFile {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(connId, "connId");
        Objects.requireNonNull(schema, "schema");
        Objects.requireNonNull(pick, "pick");
        Objects.requireNonNull(afterRead, "afterRead");
        Objects.requireNonNull(node, "node");
    }

    /**
     * The default options: no path, the {@code "csv"} format, no connection, schema, pick or move after the read,
     * and {@link NodeOptions#defaults()}.
     *
     * @return the default options
     */
    public static SourceFile options() {
        return new SourceFile("", CSV, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                NodeOptions.defaults());
    }

    /**
     * These options with another file to read.
     *
     * @param path the file to read, such as {@code "/data/sales.csv"}
     * @return the new options
     */
    public SourceFile path(String path) {
        return new SourceFile(path, format, connId, schema, pick, afterRead, node);
    }

    /**
     * These options with another format.
     *
     * @param format the file's format, such as {@code "json"}
     * @return the new options
     */
    public SourceFile format(String format) {
        return new SourceFile(path, format, connId, schema, pick, afterRead, node);
    }

    /**
     * These options with the connection the file is read through.
     *
     * @param connId the connection's id, such as {@code "lake"}
     * @return the new options
     */
    public SourceFile connId(String connId) {
        return new SourceFile(path, format, Optional.of(Objects.requireNonNull(connId, "connId")), schema, pick,
                afterRead, node);
    }

    /**
     * These options with the columns of the rows the file holds. A {@code join} of two nodes that declare a
     * schema writes the schema of its output.
     *
     * @param schema the columns, such as {@code DatasetSchema.of(Column.of("id", DataType.int64())).closed()}
     * @return the new options
     */
    public SourceFile schema(DatasetSchema schema) {
        return new SourceFile(path, format, connId, Optional.of(Objects.requireNonNull(schema, "schema")), pick,
                afterRead, node);
    }

    /**
     * These options with the path's file name as a pattern, in which {@code *} is any text and {@code ?} any
     * character, and the file it picks among those that match. The run fails when none does. A file whose name starts
     * with a dot matches only a pattern that does too. {@link Pipeline#sourceFile(String, SourceFile)} refuses a path
     * with a wildcard in a directory. A server older than 0.29.0 does not read this, and looks for a file named as the
     * pattern is.
     *
     * @param pick which of the files is read, such as {@link FilePick#NEWEST}
     * @return the new options
     */
    public SourceFile pick(FilePick pick) {
        return new SourceFile(path, format, connId, schema, Optional.of(Objects.requireNonNull(pick, "pick")),
                afterRead, node);
    }

    /**
     * These options with what happens to the file that was read, once every node of the run has succeeded, so the next
     * run does not read it again. Until then the file stays, because a retry may have to read it again. A file that
     * cannot be moved is a warning in the run's log. {@link Pipeline#sourceFile(String, SourceFile)} refuses a move to
     * the directory the file is read from, and any move in a group. A server older than 0.29.0 does not read this, and
     * leaves the file where it is.
     *
     * @param afterRead what happens to the file, such as {@code AfterRead.moveTo("archive/")}
     * @return the new options
     */
    public SourceFile afterRead(AfterRead afterRead) {
        return new SourceFile(path, format, connId, schema, pick,
                Optional.of(Objects.requireNonNull(afterRead, "afterRead")), node);
    }

    /**
     * These options with other options every node has.
     *
     * @param node the options every node has
     * @return the new options
     */
    @Override
    public SourceFile node(NodeOptions node) {
        return new SourceFile(path, format, connId, schema, pick, afterRead, node);
    }
}
