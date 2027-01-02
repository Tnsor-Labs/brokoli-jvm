package dev.brokoli.pipeline;

import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.regex.Pattern;

/**
 * The options of a {@code migrate} node, which copies the rows a query returns from one database into a table of
 * another, the server writing the SQL from the rows. Start from {@link #options()} and change what differs:
 *
 * <pre>{@code
 * Migrate.options().sourceConnId("oltp").targetConnId("dwh").query("SELECT * FROM users").table("users")
 *         .upsert("id").chunkSize(1000)
 * }</pre>
 *
 * <p>The copy reads the whole query on every run unless it has a {@link #cursorColumn(String)}, which reads the rows
 * from the last value on, or a {@link #cdc(String, String...)}, which follows a PostgreSQL table through its change
 * log. These two, the drift policy, the delete policy and the rejects need a server 0.29.0 or newer: an older one
 * ignores them, and copies everything.
 *
 * <p>Each side is a connection or a URI; the server refuses a copy without a source and its query, or without a
 * target and its table. The server refuses an edge to or from a {@code migrate}, so the node stands alone.
 *
 * @param sourceUri the source database's URI, empty unless set
 * @param targetUri the target database's URI, empty unless set
 * @param query the query run on the source, empty unless set
 * @param table the target table, empty unless set
 * @param mode how the rows are written, {@link WriteMode#APPEND} unless set
 * @param keyColumns the columns an upsert or a cdc matches rows on, which only those two have
 * @param sourceConnId the source's connection, if set
 * @param targetConnId the target's connection, if set
 * @param dialect the target's SQL dialect, inferred from its URI or connection unless set
 * @param chunkSize how many rows go in each insert, 5000 on the server unless set
 * @param createTable whether the server creates the target table when it does not exist, if set
 * @param partition the ranges the copy is split into, if set
 * @param cursorColumn the column whose largest value a run reads from, if set
 * @param cursorNullPolicy what a run does when rows have no value in the cursor column, if set
 * @param driftPolicy what a run does with a column the source gained, if set
 * @param deletePolicy what a run does with a row that left the source, if set
 * @param routeRejects whether the rows the target refuses go to a table of their own, if set
 * @param sourceTable the table a cdc follows, which makes the copy a cdc, if set
 * @param cdcMaxBatch how many changes a run of a cdc applies, 10000 on the server unless set
 * @param dedupPolicy which row an upsert writes when several rows have the same key columns, if set
 * @param node the options every node has
 */
public record Migrate(String sourceUri, String targetUri, String query, String table, WriteMode mode,
        List<String> keyColumns, Optional<String> sourceConnId, Optional<String> targetConnId,
        Optional<String> dialect, OptionalInt chunkSize, Optional<Boolean> createTable,
        Optional<MigratePartition> partition, Optional<String> cursorColumn,
        Optional<CursorNullPolicy> cursorNullPolicy, Optional<DriftPolicy> driftPolicy,
        Optional<DeletePolicy> deletePolicy, Optional<Boolean> routeRejects, Optional<String> sourceTable,
        OptionalInt cdcMaxBatch, Optional<DedupPolicy> dedupPolicy, NodeOptions node) implements WithPool<Migrate> {

    private static final Pattern COLUMN_NAME = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");

    /**
     * Creates the options, with a copy of the key columns.
     *
     * @param sourceUri the source's URI
     * @param targetUri the target's URI
     * @param query the query
     * @param table the target table
     * @param mode how the rows are written
     * @param keyColumns the key columns of an upsert or a cdc
     * @param sourceConnId the source's connection, if set
     * @param targetConnId the target's connection, if set
     * @param dialect the target's dialect, if set
     * @param chunkSize the rows in each insert, if set
     * @param createTable whether the server creates the table, if set
     * @param partition the partition, if set
     * @param cursorColumn the cursor column, if set
     * @param cursorNullPolicy what a run does when rows have no cursor value, if set
     * @param driftPolicy what a run does with a new column, if set
     * @param deletePolicy what a run does with a row that left the source, if set
     * @param routeRejects whether refused rows go to a table of their own, if set
     * @param sourceTable the table a cdc follows, if set
     * @param cdcMaxBatch the changes a run of a cdc applies, if set
     * @param dedupPolicy which row of a key an upsert writes, if set
     * @param node the options every node has
     * @throws IllegalArgumentException if an upsert or a cdc has no key columns, or a copy that is neither has them,
     *         the chunk size or the cdc's max batch is not positive, the cursor column is not a simple SQL
     *         identifier, or the source table is blank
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
        Objects.requireNonNull(cursorColumn, "cursorColumn");
        Objects.requireNonNull(cursorNullPolicy, "cursorNullPolicy");
        Objects.requireNonNull(driftPolicy, "driftPolicy");
        Objects.requireNonNull(deletePolicy, "deletePolicy");
        Objects.requireNonNull(routeRejects, "routeRejects");
        Objects.requireNonNull(sourceTable, "sourceTable");
        Objects.requireNonNull(cdcMaxBatch, "cdcMaxBatch");
        Objects.requireNonNull(dedupPolicy, "dedupPolicy");
        Objects.requireNonNull(node, "node");
        if (mode == WriteMode.UPSERT && keyColumns.isEmpty()) {
            throw new IllegalArgumentException("an upsert needs the key columns it matches rows on; give them with"
                    + " upsert(\"id\")");
        }
        if (sourceTable.filter(String::isBlank).isPresent()) {
            throw new IllegalArgumentException("the source table of a cdc is blank");
        }
        if (sourceTable.isPresent() && keyColumns.isEmpty()) {
            throw new IllegalArgumentException("a cdc of " + sourceTable.get() + " needs the key columns it matches rows"
                    + " on; give them with cdc(\"" + sourceTable.get() + "\", \"id\")");
        }
        if (mode != WriteMode.UPSERT && sourceTable.isEmpty() && !keyColumns.isEmpty()) {
            throw new IllegalArgumentException("the key columns " + keyColumns + " are only written for an upsert or a"
                    + " cdc, but the mode is " + mode.irValue());
        }
        cursorColumn.ifPresent(column -> {
            if (!COLUMN_NAME.matcher(column).matches()) {
                throw new IllegalArgumentException("the cursor column " + column + " is not a simple SQL identifier:"
                        + " letters, digits and underscores, not starting with a digit");
            }
        });
        requirePositive("chunk size", chunkSize);
        requirePositive("cdc max batch", cdcMaxBatch);
    }

    /**
     * The default options: no source, query, target or table, {@link WriteMode#APPEND}, and
     * {@link NodeOptions#defaults()}.
     *
     * @return the default options
     */
    public static Migrate options() {
        return new Migrate("", "", "", "", WriteMode.APPEND, List.of(), Optional.empty(), Optional.empty(),
                Optional.empty(), OptionalInt.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                OptionalInt.empty(), Optional.empty(), NodeOptions.defaults());
    }

    /**
     * These options with the source database's URI, in place of a connection.
     *
     * @param sourceUri the URI, such as {@code "postgres://oltp:5432/shop"}
     * @return the new options
     */
    public Migrate sourceUri(String sourceUri) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy,
                routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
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
                chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy,
                routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with the query run on the source. A {@code ${param...}} reference in it is bound, and refused in
     * the same places, as {@link SourceDb#query(String)} says.
     *
     * @param query the query, such as {@code "SELECT * FROM users"}
     * @return the new options
     */
    public Migrate query(String query) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy,
                routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with the target table.
     *
     * @param table the table, such as {@code "analytics.users"}
     * @return the new options
     */
    public Migrate table(String table) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy,
                routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with the rows appended or the table overwritten. An upsert is set by {@link #upsert(String...)},
     * which gives its key columns with it. A {@link #cdc(String, String...)} keeps its key columns, and the server
     * applies its changes by them whatever the mode is.
     *
     * @param mode {@link WriteMode#APPEND} or {@link WriteMode#OVERWRITE}
     * @return the new options, with no key columns unless they are a cdc's
     * @throws IllegalArgumentException if the mode is {@link WriteMode#UPSERT}
     */
    public Migrate mode(WriteMode mode) {
        if (mode == WriteMode.UPSERT) {
            throw new IllegalArgumentException("an upsert needs the key columns it matches rows on; give them with"
                    + " upsert(\"id\") instead of mode(WriteMode.UPSERT)");
        }
        List<String> kept = sourceTable.isPresent() ? keyColumns : List.of();
        return new Migrate(sourceUri, targetUri, query, table, mode, kept, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy,
                routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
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
                targetConnId, dialect, chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy,
                deletePolicy, routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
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
                createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy, routeRejects,
                sourceTable, cdcMaxBatch, dedupPolicy, node);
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
                partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy, routeRejects, sourceTable,
                cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with the target's SQL dialect.
     *
     * @param dialect the dialect, such as {@code "postgres"}
     * @return the new options
     */
    public Migrate dialect(String dialect) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId,
                Optional.of(Objects.requireNonNull(dialect, "dialect")), chunkSize, createTable, partition,
                cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy, routeRejects, sourceTable, cdcMaxBatch,
                dedupPolicy, node);
    }

    /**
     * These options with how many rows go in each insert.
     *
     * @param chunkSize the number of rows, such as {@code 1000}
     * @return the new options
     */
    public Migrate chunkSize(int chunkSize) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                OptionalInt.of(chunkSize), createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy,
                deletePolicy, routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with whether the server creates the target table when it does not exist.
     *
     * @param createTable whether to create the table
     * @return the new options
     */
    public Migrate createTable(boolean createTable) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, Optional.of(createTable), partition, cursorColumn, cursorNullPolicy, driftPolicy,
                deletePolicy, routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with the ranges the copy is split into. {@link Pipeline#migrate(String, Migrate)} refuses a
     * partitioned copy that is not an upsert whose key columns hold the partition column, that creates the table, or
     * that has a cursor column, a cdc or a delete policy.
     *
     * @param partition the partition
     * @return the new options
     */
    public Migrate partition(MigratePartition partition) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, Optional.of(Objects.requireNonNull(partition, "partition")), cursorColumn,
                cursorNullPolicy, driftPolicy, deletePolicy, routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with the copy made incremental: the first run copies everything, and each later one reads the rows
     * at or past the largest value it has seen in the column. It does not see a row deleted at the source.
     * {@link Pipeline#migrate(String, Migrate)} refuses one that is not an upsert, because the rows with exactly that
     * value are read again, and one with a delete policy, a cdc or a partition.
     *
     * <p>After a change of the source, the query, this column or the target, a server v0.40.1 or newer copies
     * everything once more, if the node has run on such a server before the change. Otherwise the run goes on from the
     * value the server has, and never copies the rows below it.
     *
     * @param cursorColumn the column, such as {@code "updated_at"}
     * @return the new options
     * @throws IllegalArgumentException if the column is not a simple SQL identifier
     */
    public Migrate cursorColumn(String cursorColumn) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, Optional.of(Objects.requireNonNull(cursorColumn, "cursorColumn")),
                cursorNullPolicy, driftPolicy, deletePolicy, routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with what a run does when rows have no value in the {@link #cursorColumn(String)}. A later run
     * never reads such rows. Unless this is set, the server does not look for them. It has no effect without a cursor
     * column.
     *
     * @param cursorNullPolicy whether the run stops or warns
     * @return the new options
     */
    public Migrate cursorNullPolicy(CursorNullPolicy cursorNullPolicy) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, cursorColumn,
                Optional.of(Objects.requireNonNull(cursorNullPolicy, "cursorNullPolicy")), driftPolicy, deletePolicy,
                routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with what a run does with a column the source has and the target table does not. It has no effect
     * without {@link #createTable(boolean)}. In a {@link #cdc(String, String...)} it needs a server v0.40.1 or newer:
     * on an older one a new column makes every later run fail.
     *
     * @param driftPolicy whether the run adds the column, fails or ignores it
     * @return the new options
     */
    public Migrate driftPolicy(DriftPolicy driftPolicy) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, cursorColumn, cursorNullPolicy,
                Optional.of(Objects.requireNonNull(driftPolicy, "driftPolicy")), deletePolicy, routeRejects,
                sourceTable, cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with what a run does with a row that left the source, which otherwise stays in the target as it
     * is. {@link Pipeline#migrate(String, Migrate)} refuses it without key columns to tell rows apart, which
     * {@link #upsert(String...)} or {@link #cdc(String, String...)} gives, and with a cursor column or a partition.
     *
     * @param deletePolicy what happens to the row
     * @return the new options
     */
    public Migrate deletePolicy(DeletePolicy deletePolicy) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy,
                Optional.of(Objects.requireNonNull(deletePolicy, "deletePolicy")), routeRejects, sourceTable,
                cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with whether the rows the target refuses are written to a table named after the target's with
     * {@code _rejects} at the end, and the run goes on. Otherwise the run fails on the first one.
     *
     * @param routeRejects whether to go on without the refused rows
     * @return the new options
     */
    public Migrate routeRejects(boolean routeRejects) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy,
                Optional.of(routeRejects), sourceTable, cdcMaxBatch, dedupPolicy, node);
    }

    /**
     * These options with the copy made a cdc, which follows a PostgreSQL table through its change log, deletes
     * included. The first run copies the table and each later one applies the changes since. Without a
     * {@link #query(String)}, the first run copies every column and row of the table.
     *
     * <p>The source needs {@code wal_level=logical} and a role that may replicate and owns the table. The key columns
     * must be its primary key, unless the table has {@code REPLICA IDENTITY FULL}.
     * {@link Pipeline#migrate(String, Migrate)} refuses a cdc with a cursor column or a partition, and one into the
     * URI of a ClickHouse database.
     *
     * @param sourceTable the table to follow, such as {@code "public.orders"}
     * @param keyColumns the columns rows are matched on, such as {@code "id"}, in place of any set before
     * @return the new options
     * @throws IllegalArgumentException if the table is blank or no key column is given
     * @throws NullPointerException if the table or a key column is {@code null}
     */
    public Migrate cdc(String sourceTable, String... keyColumns) {
        return new Migrate(sourceUri, targetUri, query, table, mode, List.of(keyColumns), sourceConnId, targetConnId,
                dialect, chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy,
                routeRejects, Optional.of(Objects.requireNonNull(sourceTable, "sourceTable")), cdcMaxBatch, dedupPolicy,
                node);
    }

    /**
     * These options with how many changes one run of a {@link #cdc(String, String...)} applies before it stops, at the
     * end of a transaction. It has no effect without a cdc.
     *
     * @param cdcMaxBatch the number of changes, such as {@code 500}
     * @return the new options
     * @throws IllegalArgumentException if the number is not positive
     */
    public Migrate cdcMaxBatch(int cdcMaxBatch) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy,
                routeRejects, sourceTable, OptionalInt.of(cdcMaxBatch), dedupPolicy, node);
    }

    /**
     * These options with which row is written when several rows of the input have the same key columns. It has no
     * effect on a copy that appends or overwrites, nor on the changes of a {@link #cdc(String, String...)}. A server
     * older than 0.34.2 ignores it for most databases and writes the last row.
     *
     * <p>SQLite only knows {@link DedupPolicy#LATEST}. {@link Pipeline#migrate(String, Migrate)} refuses another one
     * for the URI of a SQLite database, and the run fails when a connection leads to one. With another policy than
     * {@link DedupPolicy#LATEST}, a row that the target refuses fails the run also with {@link #routeRejects(boolean)}.
     *
     * @param dedupPolicy which row is written
     * @return the new options
     */
    public Migrate dedupPolicy(DedupPolicy dedupPolicy) {
        return new Migrate(sourceUri, targetUri, query, table, mode, keyColumns, sourceConnId, targetConnId, dialect,
                chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy,
                routeRejects, sourceTable, cdcMaxBatch,
                Optional.of(Objects.requireNonNull(dedupPolicy, "dedupPolicy")), node);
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
                chunkSize, createTable, partition, cursorColumn, cursorNullPolicy, driftPolicy, deletePolicy,
                routeRejects, sourceTable, cdcMaxBatch, dedupPolicy, node);
    }

    private static void requirePositive(String option, OptionalInt value) {
        value.ifPresent(number -> {
            if (number < 1) {
                throw new IllegalArgumentException("the " + option + " " + number + " is not positive");
            }
        });
    }
}
