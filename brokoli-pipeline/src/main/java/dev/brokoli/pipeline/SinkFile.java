package dev.brokoli.pipeline;

import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The options of a {@code sink_file} node, which writes its input to a CSV, JSON or SQL file. Start from
 * {@link #options()} and change what differs:
 *
 * <pre>{@code
 * SinkFile.options().path("/data/out.json").format("json")
 * SinkFile.options().path("/data/customers.sql").format("sql").table("customers").dialect("postgres")
 * SinkFile.options().path("archive/events.csv").connId("exports-s3").partSizeMb(64)
 * SinkFile.options().path("orders/${item.region}.csv").map(NodeMap.over(orders).groupBy("region"))
 * }</pre>
 *
 * <p>The format {@code "sql"} writes {@code INSERT} statements. The table, the dialect, whether the table is created
 * and the batch size are read only for that format; for any other the server ignores them. A server older than
 * 0.11.11 writes JSON in its place.
 *
 * @param path the file to write, empty unless set; the server refuses a {@code sink_file} without one
 * @param format the file's format, {@code "csv"}, {@code "json"} or {@code "sql"}, {@code "csv"} unless set; the
 *        server refuses any other format, and one older than 0.31.0 writes it as JSON
 * @param compress the file's compression, {@code "gzip"}, if set; the server refuses any other compression, and one
 *        older than 0.31.0 does not read it and writes the file uncompressed
 * @param connId the connection the file is written through, such as an object store, if set
 * @param table the table an SQL file inserts into, if set; the server's default is the file's name
 * @param dialect the SQL dialect that decides how an SQL file quotes names, such as {@code "postgres"}, if set
 * @param createTable whether an SQL file creates the table first, if set
 * @param batchSize how many rows go in one statement of an SQL file, if set; the server's default is 100
 * @param partSizeMb the size in MiB of the parts a file on S3 or Azure is sent in, if set; the server's default is 16
 * @param map the collection the node writes one file per item of, if set
 * @param node the options every node has
 */
public record SinkFile(String path, String format, Optional<String> compress, Optional<String> connId,
        Optional<String> table, Optional<String> dialect, Optional<Boolean> createTable, OptionalInt batchSize,
        OptionalInt partSizeMb, Optional<NodeMap> map, NodeOptions node) implements WithPool<SinkFile> {

    private static final String CSV = "csv";
    private static final int MIN_PART_SIZE_MB = 5;
    private static final int MAX_PART_SIZE_MB = 1024;

    /**
     * Creates the options.
     *
     * @param path the file to write
     * @param format the file's format
     * @param compress the file's compression, if set
     * @param connId the connection, if set
     * @param table the table an SQL file inserts into, if set
     * @param dialect the SQL dialect of an SQL file, if set
     * @param createTable whether an SQL file creates the table first, if set
     * @param batchSize how many rows go in one statement of an SQL file, if set
     * @param partSizeMb the size in MiB of the parts of a file on S3 or Azure, if set
     * @param map the collection the node writes one file per item of, if set
     * @param node the options every node has
     * @throws IllegalArgumentException if the batch size is not positive, or the part size is not from 5 to 1024
     * @throws NullPointerException if a value is {@code null}
     */
    public SinkFile {
        Objects.requireNonNull(path, "path");
        Objects.requireNonNull(format, "format");
        Objects.requireNonNull(compress, "compress");
        Objects.requireNonNull(connId, "connId");
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(dialect, "dialect");
        Objects.requireNonNull(createTable, "createTable");
        Objects.requireNonNull(batchSize, "batchSize");
        Objects.requireNonNull(partSizeMb, "partSizeMb");
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(node, "node");
        batchSize.ifPresent(size -> {
            if (size <= 0) {
                throw new IllegalArgumentException("batch size " + size + " is not positive");
            }
        });
        partSizeMb.ifPresent(size -> {
            if (size < MIN_PART_SIZE_MB || size > MAX_PART_SIZE_MB) {
                throw new IllegalArgumentException("a part size of " + size + " MiB is not from " + MIN_PART_SIZE_MB
                        + " to " + MAX_PART_SIZE_MB);
            }
        });
    }

    /**
     * The default options: no path, the {@code "csv"} format, no compression, connection, SQL option, part size or
     * map, and {@link NodeOptions#defaults()}.
     *
     * @return the default options
     */
    public static SinkFile options() {
        return new SinkFile("", CSV, Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), OptionalInt.empty(), OptionalInt.empty(), Optional.empty(), NodeOptions.defaults());
    }

    /**
     * These options with another file to write.
     *
     * @param path the file to write, such as {@code "/data/out.csv"}
     * @return the new options
     */
    public SinkFile path(String path) {
        return new SinkFile(path, format, compress, connId, table, dialect, createTable, batchSize, partSizeMb, map,
                node);
    }

    /**
     * These options with another format.
     *
     * @param format the file's format, {@code "csv"}, {@code "json"} or {@code "sql"}; the server refuses any
     *        other format, and one older than 0.31.0 writes it as JSON
     * @return the new options
     */
    public SinkFile format(String format) {
        return new SinkFile(path, format, compress, connId, table, dialect, createTable, batchSize, partSizeMb, map,
                node);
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
        return new SinkFile(path, format, Optional.of(Objects.requireNonNull(compress, "compress")), connId, table,
                dialect, createTable, batchSize, partSizeMb, map, node);
    }

    /**
     * These options with the connection the file is written through.
     *
     * @param connId the connection's id, such as {@code "lake"}
     * @return the new options
     */
    public SinkFile connId(String connId) {
        return new SinkFile(path, format, compress, Optional.of(Objects.requireNonNull(connId, "connId")), table,
                dialect, createTable, batchSize, partSizeMb, map, node);
    }

    /**
     * These options with the table an SQL file inserts into.
     *
     * @param table the table, such as {@code "customers"}
     * @return the new options
     */
    public SinkFile table(String table) {
        return new SinkFile(path, format, compress, connId, Optional.of(Objects.requireNonNull(table, "table")),
                dialect, createTable, batchSize, partSizeMb, map, node);
    }

    /**
     * These options with the SQL dialect of an SQL file, which decides how names are quoted.
     *
     * @param dialect the dialect, such as {@code "postgres"} or {@code "mysql"}
     * @return the new options
     */
    public SinkFile dialect(String dialect) {
        return new SinkFile(path, format, compress, connId, table,
                Optional.of(Objects.requireNonNull(dialect, "dialect")), createTable, batchSize, partSizeMb, map, node);
    }

    /**
     * These options with whether an SQL file starts with a {@code CREATE TABLE}.
     *
     * @param createTable whether the file creates the table
     * @return the new options
     */
    public SinkFile createTable(boolean createTable) {
        return new SinkFile(path, format, compress, connId, table, dialect, Optional.of(createTable), batchSize,
                partSizeMb, map, node);
    }

    /**
     * These options with how many rows go in one statement of an SQL file.
     *
     * @param batchSize the rows per statement, such as {@code 50}
     * @return the new options
     * @throws IllegalArgumentException if the batch size is not positive
     */
    public SinkFile batchSize(int batchSize) {
        return new SinkFile(path, format, compress, connId, table, dialect, createTable, OptionalInt.of(batchSize),
                partSizeMb, map, node);
    }

    /**
     * These options with the size of the parts in which the server sends a file to S3 or Azure. S3 takes 10,000 parts
     * and Azure 50,000, so with the server's 16 MiB a file can have 156 GiB on S3 and 781 GiB on Azure; a larger one
     * needs larger parts. The server holds several parts in memory at once. It has no effect without a connection to
     * S3 or Azure, and a server older than 0.34.2 ignores it.
     *
     * @param partSizeMb the size of a part in MiB, from 5 to 1024, such as {@code 64}
     * @return the new options
     * @throws IllegalArgumentException if the size is not from 5 to 1024
     */
    public SinkFile partSizeMb(int partSizeMb) {
        return new SinkFile(path, format, compress, connId, table, dialect, createTable, batchSize,
                OptionalInt.of(partSizeMb), map, node);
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
        return new SinkFile(path, format, compress, connId, table, dialect, createTable, batchSize, partSizeMb,
                Optional.of(Objects.requireNonNull(map, "map")), node);
    }

    /**
     * These options with other options every node has.
     *
     * @param node the options every node has
     * @return the new options
     */
    @Override
    public SinkFile node(NodeOptions node) {
        return new SinkFile(path, format, compress, connId, table, dialect, createTable, batchSize, partSizeMb, map,
                node);
    }
}
