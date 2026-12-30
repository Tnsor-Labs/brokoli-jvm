package dev.brokoli.pipeline;

import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The options of a {@code sink_db} node, which writes its input to a database table. The server writes the SQL
 * from the input's rows. Start from {@link #options()} and change what differs:
 *
 * <pre>{@code
 * SinkDb.options().table("orders_enriched").connId("warehouse").upsert("id")
 * }</pre>
 *
 * @param table the table to write, empty unless set; the server refuses a {@code sink_db} without one
 * @param mode how the rows are written, {@link WriteMode#APPEND} unless set
 * @param keyColumns the columns an upsert matches rows on, which only an upsert has
 * @param connId the connection the table is written through, if set
 * @param uri the database's URI, in place of a connection, if set
 * @param truncate whether an overwrite clears the table with {@code TRUNCATE} instead of {@code DELETE}, if set
 * @param createTable whether the server creates the table from the input's columns when it does not exist, if set
 * @param tableEngine the engine of a table the server creates on ClickHouse, if set
 * @param dedupPolicy which row an upsert writes when several rows have the same key columns, if set
 * @param map the collection the node upserts once per item of, if set
 * @param node the options every node has
 */
public record SinkDb(String table, WriteMode mode, List<String> keyColumns, Optional<String> connId,
        Optional<String> uri, Optional<Boolean> truncate, Optional<Boolean> createTable, Optional<String> tableEngine,
        Optional<DedupPolicy> dedupPolicy, Optional<NodeMap> map, NodeOptions node) implements WithPool<SinkDb> {

    /**
     * Creates the options, with a copy of the key columns.
     *
     * @param table the table
     * @param mode how the rows are written
     * @param keyColumns the key columns of an upsert
     * @param connId the connection, if set
     * @param uri the database's URI, if set
     * @param truncate whether an overwrite truncates, if set
     * @param createTable whether the server creates the table, if set
     * @param tableEngine the engine of a created ClickHouse table, if set
     * @param dedupPolicy which row of a key an upsert writes, if set
     * @param map the collection the node upserts once per item of, if set
     * @param node the options every node has
     * @throws IllegalArgumentException if the mode is an upsert with no key columns, or another mode with key
     *         columns
     * @throws NullPointerException if a value, or a key column, is {@code null}
     */
    public SinkDb {
        Objects.requireNonNull(table, "table");
        Objects.requireNonNull(mode, "mode");
        keyColumns = List.copyOf(keyColumns);
        Objects.requireNonNull(connId, "connId");
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(truncate, "truncate");
        Objects.requireNonNull(createTable, "createTable");
        Objects.requireNonNull(tableEngine, "tableEngine");
        Objects.requireNonNull(dedupPolicy, "dedupPolicy");
        Objects.requireNonNull(map, "map");
        Objects.requireNonNull(node, "node");
        if (mode == WriteMode.UPSERT && keyColumns.isEmpty()) {
            throw new IllegalArgumentException("an upsert needs the key columns it matches rows on; give them with"
                    + " upsert(\"id\")");
        }
        if (mode != WriteMode.UPSERT && !keyColumns.isEmpty()) {
            throw new IllegalArgumentException("the key columns " + keyColumns + " are only written for an upsert,"
                    + " but the mode is " + mode.irValue());
        }
    }

    /**
     * The default options: no table, {@link WriteMode#APPEND}, no connection, URI or map, and
     * {@link NodeOptions#defaults()}.
     *
     * @return the default options
     */
    public static SinkDb options() {
        return new SinkDb("", WriteMode.APPEND, List.of(), Optional.empty(), Optional.empty(), Optional.empty(),
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), NodeOptions.defaults());
    }

    /**
     * These options with another table.
     *
     * @param table the table, such as {@code "public.orders"}
     * @return the new options
     */
    public SinkDb table(String table) {
        return new SinkDb(table, mode, keyColumns, connId, uri, truncate, createTable, tableEngine, dedupPolicy, map,
                node);
    }

    /**
     * These options with the rows appended or the table overwritten. An upsert is set by {@link #upsert(String...)},
     * which gives its key columns with it.
     *
     * @param mode {@link WriteMode#APPEND} or {@link WriteMode#OVERWRITE}
     * @return the new options, with no key columns
     * @throws IllegalArgumentException if the mode is {@link WriteMode#UPSERT}
     */
    public SinkDb mode(WriteMode mode) {
        if (mode == WriteMode.UPSERT) {
            throw new IllegalArgumentException("an upsert needs the key columns it matches rows on; give them with"
                    + " upsert(\"id\") instead of mode(WriteMode.UPSERT)");
        }
        return new SinkDb(table, mode, List.of(), connId, uri, truncate, createTable, tableEngine, dedupPolicy, map,
                node);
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
    public SinkDb upsert(String... keyColumns) {
        return new SinkDb(table, WriteMode.UPSERT, List.of(keyColumns), connId, uri, truncate, createTable, tableEngine,
                dedupPolicy, map, node);
    }

    /**
     * These options with the connection the table is written through.
     *
     * @param connId the connection's id, such as {@code "warehouse"}
     * @return the new options
     */
    public SinkDb connId(String connId) {
        return new SinkDb(table, mode, keyColumns, Optional.of(Objects.requireNonNull(connId, "connId")), uri, truncate,
                createTable, tableEngine, dedupPolicy, map, node);
    }

    /**
     * These options with the database's URI, in place of a connection. {@link Pipeline#sinkDb(String, SinkDb)}
     * refuses the URI of a ClickHouse database for an upsert, which ClickHouse does not have. The server refuses a
     * database it does not write to yet when the pipeline is saved. A connection is not checked, since only the
     * server knows its database.
     *
     * @param uri the URI, such as {@code "postgres://db:5432/shop"}
     * @return the new options
     */
    public SinkDb uri(String uri) {
        return new SinkDb(table, mode, keyColumns, connId, Optional.of(Objects.requireNonNull(uri, "uri")), truncate,
                createTable, tableEngine, dedupPolicy, map, node);
    }

    /**
     * These options with whether an overwrite clears the table with {@code TRUNCATE}, which leaves no dead rows but
     * blocks readers of the table for the whole load, instead of {@code DELETE}.
     *
     * @param truncate whether to truncate
     * @return the new options
     */
    public SinkDb truncate(boolean truncate) {
        return new SinkDb(table, mode, keyColumns, connId, uri, Optional.of(truncate), createTable, tableEngine,
                dedupPolicy, map, node);
    }

    /**
     * These options with whether the server creates the table from the input's columns when it does not exist.
     *
     * @param createTable whether to create the table
     * @return the new options
     */
    public SinkDb createTable(boolean createTable) {
        return new SinkDb(table, mode, keyColumns, connId, uri, truncate, Optional.of(createTable), tableEngine,
                dedupPolicy, map, node);
    }

    /**
     * These options with the engine of a table the server creates on ClickHouse, {@code MergeTree} unless set.
     *
     * @param tableEngine the engine, such as {@code "ReplacingMergeTree"}
     * @return the new options
     */
    public SinkDb tableEngine(String tableEngine) {
        return new SinkDb(table, mode, keyColumns, connId, uri, truncate, createTable,
                Optional.of(Objects.requireNonNull(tableEngine, "tableEngine")), dedupPolicy, map, node);
    }

    /**
     * These options with which row is written when several rows of the input have the same key columns. It has no
     * effect on rows that are appended or overwrite the table. A server older than 0.34.2 ignores it for most databases
     * and writes the last row.
     *
     * <p>SQLite only knows {@link DedupPolicy#LATEST}. {@link Pipeline#sinkDb(String, SinkDb)} refuses another one for
     * the URI of a SQLite database, and the run fails when a connection leads to one.
     *
     * @param dedupPolicy which row is written
     * @return the new options
     */
    public SinkDb dedupPolicy(DedupPolicy dedupPolicy) {
        return new SinkDb(table, mode, keyColumns, connId, uri, truncate, createTable, tableEngine,
                Optional.of(Objects.requireNonNull(dedupPolicy, "dedupPolicy")), map, node);
    }

    /**
     * These options with an upsert per item of a collection, whose rows are the node's input. The items commit one by
     * one, so {@link Pipeline#sinkDb(String, SinkDb)} refuses any other mode, which a resumed run would write twice,
     * and a sink that creates or truncates the table, or has an {@code ${item...}} reference in any option. The node
     * fails when two items have a row with the same key columns.
     *
     * @param map the collection, such as {@code NodeMap.over(orders).groupBy("region")}
     * @return the new options
     */
    public SinkDb map(NodeMap map) {
        return new SinkDb(table, mode, keyColumns, connId, uri, truncate, createTable, tableEngine, dedupPolicy,
                Optional.of(Objects.requireNonNull(map, "map")), node);
    }

    /**
     * These options with other options every node has.
     *
     * @param node the options every node has
     * @return the new options
     */
    @Override
    public SinkDb node(NodeOptions node) {
        return new SinkDb(table, mode, keyColumns, connId, uri, truncate, createTable, tableEngine, dedupPolicy, map,
                node);
    }
}
