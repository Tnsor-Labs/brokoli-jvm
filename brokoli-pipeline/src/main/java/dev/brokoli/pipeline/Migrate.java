package dev.brokoli.pipeline;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * The options of a {@code migrate} node, which copies the rows a query returns from one database into a table of
 * another, the server writing the SQL from the rows. Start from {@link #options()} and change what differs:
 *
 * <pre>{@code
 * Migrate.options().sourceConnId("oltp").targetConnId("dwh").query("SELECT * FROM users").table("users")
 *         .upsert("id").chunkSize(1000)
 * }</pre>
 *
 * <p>Each side is a connection or a URI; the server refuses a copy without a source and its query, or without a
 * target and its table. The server refuses an edge to or from a {@code migrate}, so the node stands alone.
 *
 * @param sourceUri the source database's URI, empty unless set
 * @param targetUri the target database's URI, empty unless set
 * @param query the query run on the source, empty unless set
 * @param table the target table, empty unless set
 * @param mode how the rows are written, {@link WriteMode#APPEND} unless set
 * @param keyColumns the columns an upsert matches rows on, which only an upsert has
 * @param sourceConnId the source's connection, if set
 * @param targetConnId the target's connection, if set
 * @param dialect the target's SQL dialect, inferred from its URI or connection unless set
 * @param chunkSize how many rows go in each insert, 5000 on the server unless set
 * @param createTable whether the server creates the target table when it does not exist, if set
 * @param partition the ranges the copy is split into, if set
 * @param node the options every node has
 */
public record Migrate(String sourceUri, String targetUri, String query, String table, WriteMode mode,
        List<String> keyColumns, Optional<String> sourceConnId, Optional<String> targetConnId,
        Optional<String> dialect, OptionalInt chunkSize, Optional<Boolean> createTable,
        Optional<MigratePartition> partition, NodeOptions node) implements WithPool<Migrate> {

    /**
     * Creates the options, with a copy of the key columns.
     *
     * @param sourceUri the source's URI
     * @param targetUri the target's URI
     * @param query the query
     * @param table the target table
     * @param mode how the rows are written
     * @param keyColumns the key columns of an upsert
     * @param sourceConnId the source's connection, if set
     * @param targetConnId the target's connection, if set
     * @param dialect the target's dialect, if set
     * @param chunkSize the rows in each insert, if set
     * @param createTable whether the server creates the table, if set
     * @param partition the partition, if set
     * @param node the options every node has
     * @throws IllegalArgumentException if the mode is an upsert with no key columns, or another mode with key
     *         columns, or the chunk size is not positive
     * @throws NullPointerException if a value, or a key column, is {@code null}
     */
    public Migrate {
        Objects.requireNonNull(sourceUri, "sourceUri");
        Objects.requireNonNull(targetUri, "targetUri");
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(mode, "mode");
        keyColumns = List.copyOf(keyColumns);
        Objects.requireNonNull(sourceConnId, "sourceConnId");
        Objects.requireNonNull(targetConnId, "targetConnId");
        Objects.requireNonNull(dialect, "dialect");
        Objects.requireNonNull(chunkSize, "chunkSize");
        Objects.requireNonNull(createTable, "createTable");
        Objects.requireNonNull(partition, "partition");
        Objects.requireNonNull(node, "node");
        if (mode == WriteMode.UPSERT && keyColumns.isEmpty()) {
            throw new IllegalArgumentException("an upsert needs the key columns it matches rows on; give them with"
                    + " upsert(\"id\")");
        }
        if (mode != WriteMode.UPSERT && !keyColumns.isEmpty()) {
            throw new IllegalArgumentException("the key columns " + keyColumns + " are only written for an upsert,"
                    + " but the mode is " + mode.irValue());
        }
        chunkSize.ifPresent(size -> {
            if (size < 1) {
                throw new IllegalArgumentException("the chunk size " + size + " is not positive");
            }
        });
    }

    /**
     * The default options: no source, query, target or table, {@link WriteMode#APPEND}, and
     * {@link NodeOptions#defaults()}.
     *
     * @return the default options
     */
    public static Migrate options() {
        return new Migrate("", "", "", "", WriteMode.APPEND, List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), OptionalInt.empty(), Optional.empty(), Optional.empty(), NodeOptions.defaults());
    }

    /**
     * These options with the source database's URI, in place of a connection.
     *
     * @param sourceUri the URI, such as {@code "postgres://oltp:5432/shop"}
     * @return the new options
     */
    public Migrate sourceUri(String sourceUri) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, node);
    }

    /**
     * These options with the target database's URI, in place of a connection.
     * {@link Pipeline#migrate(String, Migrate)} refuses the URI of a ClickHouse database for an upsert, which
     * ClickHouse does not have. The server refuses a database it does not write to yet, when the pipeline is saved
     * or when the node runs. A connection is not checked, since only the server knows its database.
     *
     * @param targetUri the URI, such as {@code "postgres://dwh:5432/shop"}
     * @return the new options
     */
    public Migrate targetUri(String targetUri) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, node);
    }

    /**
     * These options with the query run on the source.
     *
     * @param query the query, such as {@code "SELECT * FROM users"}
     * @return the new options
     */
    public Migrate query(String query) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, node);
    }

    /**
     * These options with the target table.
     *
     * @param table the table, such as {@code "analytics.users"}
     * @return the new options
     */
    public Migrate table(String table) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, node);
    }

    /**
     * These options with the rows appended or the table overwritten. An upsert is set by {@link #upsert(String...)},
     * which gives its key columns with it.
     *
     * @param mode {@link WriteMode#APPEND} or {@link WriteMode#OVERWRITE}
     * @return the new options, with no key columns
     * @throws IllegalArgumentException if the mode is {@link WriteMode#UPSERT}
     */
    public Migrate mode(WriteMode mode) {
        if (mode == WriteMode.UPSERT) {
            throw new IllegalArgumentException("an upsert needs the key columns it matches rows on; give them with"
                    + " upsert(\"id\") instead of mode(WriteMode.UPSERT)");
        }
        return new Migrate(sourceUri, targetUri, query, table, mode, List.of(), sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, node);
    }

    /**
     * These options with the rows upserted: inserted, and updated where their key columns match a row of the
     * table.
     *
     * @param keyColumns the columns rows are matched on, such as {@code "id"}
     * @return the new options
     * @throws IllegalArgumentException if no key column is given
     * @throws NullPointerException if a key column is {@code null}
     */
    public Migrate upsert(String... keyColumns) {
        return new Migrate(sourceUri, targetUri, query, table, WriteMode.UPSERT, List.of(keyColumns), sourceConnId,
                targetConnId, dialect, chunkSize, createTable, partition, node);
    }

    /**
     * These options with the source's connection.
     *
     * @param sourceConnId the connection's id, such as {@code "oltp"}
     * @return the new options
     */
    public Migrate sourceConnId(String sourceConnId) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns,
                Optional.of(Objects.requireNonNull(sourceConnId, "sourceConnId")), targetConnId, dialect, chunkSize,
                createTable, partition, node);
    }

    /**
     * These options with the target's connection.
     *
     * @param targetConnId the connection's id, such as {@code "dwh"}
     * @return the new options
     */
    public Migrate targetConnId(String targetConnId) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId,
                Optional.of(Objects.requireNonNull(targetConnId, "targetConnId")), dialect, chunkSize, createTable,
                partition, node);
    }

    /**
     * These options with the target's SQL dialect.
     *
     * @param dialect the dialect, such as {@code "postgres"}
     * @return the new options
     */
    public Migrate dialect(String dialect) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId,
                Optional.of(Objects.requireNonNull(dialect, "dialect")), chunkSize, createTable, partition, node);
    }

    /**
     * These options with how many rows go in each insert.
     *
     * @param chunkSize the number of rows, such as {@code 1000}
     * @return the new options
     */
    public Migrate chunkSize(int chunkSize) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                OptionalInt.of(chunkSize), createTable, partition, node);
    }

    /**
     * These options with whether the server creates the target table when it does not exist.
     *
     * @param createTable whether to create the table
     * @return the new options
     */
    public Migrate createTable(boolean createTable) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, Optional.of(createTable), partition, node);
    }

    /**
     * These options with the ranges the copy is split into. {@link Pipeline#migrate(String, Migrate)} refuses a
     * partitioned copy that is not an upsert whose key columns hold the partition column, or that creates the
     * table.
     *
     * @param partition the partition
     * @return the new options
     */
    public Migrate partition(MigratePartition partition) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, Optional.of(Objects.requireNonNull(partition, "partition")), node);
    }

    /**
     * These options with other options every node has.
     *
     * @param node the options every node has
     * @return the new options
     */
    @Override
    public Migrate node(NodeOptions node) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, node);
    }
}
