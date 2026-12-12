package dev.brokoli.pipeline;

import java.util.Optional;

final class DatabaseWrites {

    private static final String DATABRICKS = "databricks://";
    private static final String REDSHIFT = "redshift://";
    private static final String SNOWFLAKE = "snowflake://";
    private static final String ORACLE = "oracle://";
    private static final String CLICKHOUSE = "clickhouse://";

    private DatabaseWrites() {
    }

    static void requireWritable(String node, String field, String uri, WriteMode mode) {
        refusal(uri, mode).ifPresent(reason -> {
            throw new PipelineException(node + ": " + field + " is " + reason);
        });
    }

    private static Optional<String> refusal(String uri, WriteMode mode) {
        if (uri.startsWith(DATABRICKS)) {
            return Optional.of("a Databricks database, which the server only reads from, because its Databricks"
                    + " driver has no transactions to leave nothing behind when a write fails; read from it with"
                    + " sourceDb and write elsewhere");
        }
        if (uri.startsWith(REDSHIFT)) {
            return Optional.of("a Redshift database, which the server only reads from, because it loads rows with"
                    + " COPY FROM STDIN and upserts with INSERT ... ON CONFLICT, and Redshift has neither");
        }
        if (uri.startsWith(SNOWFLAKE)) {
            return Optional.of("a Snowflake database, which the server only queries, because none of its writes"
                    + " has been proven on Snowflake yet");
        }
        if (uri.startsWith(ORACLE)) {
            return Optional.of("an Oracle database, which the server only reads from, because the SQL it writes"
                    + " is not yet the SQL Oracle takes");
        }
        if (uri.startsWith(CLICKHOUSE) && mode == WriteMode.UPSERT) {
            return Optional.of("a ClickHouse database, which has no upsert: a ReplacingMergeTree table removes"
                    + " duplicate rows only when it merges; append into one instead");
        }
        return Optional.empty();
    }
}
