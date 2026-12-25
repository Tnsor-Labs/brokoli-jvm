package dev.brokoli.pipeline;

final class DatabaseWrites {

    private static final String CLICKHOUSE = "clickhouse://";

    private DatabaseWrites() {
    }

    static void requireWritable(String node, String field, String uri, WriteMode mode) {
        if (isClickHouse(uri) && mode == WriteMode.UPSERT) {
            throw new PipelineException(node + ": " + field + " is a ClickHouse database, which has no upsert: a"
                    + " ReplacingMergeTree table removes duplicate rows only when it merges; append into one instead");
        }
    }

    static boolean isClickHouse(String uri) {
        return uri.startsWith(CLICKHOUSE);
    }
}
