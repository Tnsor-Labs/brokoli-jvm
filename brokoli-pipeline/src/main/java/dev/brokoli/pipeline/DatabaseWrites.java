package dev.brokoli.pipeline;

import java.util.Optional;

final class DatabaseWrites {

    private static final String CLICKHOUSE = "clickhouse://";
    private static final String SQLITE = "sqlite://";
    private static final String SCHEME_END = "://";

    private DatabaseWrites() {
    }

    static void requireWritable(String node, String field, String uri, WriteMode mode) {
        if (isClickHouse(uri) && mode == WriteMode.UPSERT) {
            throw new PipelineException(node + ": " + field + " is a ClickHouse database, which has no upsert: a"
                    + " ReplacingMergeTree table removes duplicate rows only when it merges; append into one instead");
        }
    }

    static void requireDedup(String node, String field, String uri, Optional<DedupPolicy> policy) {
        policy.filter(chosen -> chosen != DedupPolicy.LATEST && isSqlite(uri)).ifPresent(chosen -> {
            throw new PipelineException(node + ": " + field + " is a SQLite database, where an upsert always writes the"
                    + " last row of a key, so it cannot have the dedup policy " + chosen.irValue());
        });
    }

    private static boolean isSqlite(String uri) {
        return uri.startsWith(SQLITE)
                || !uri.contains(SCHEME_END) && (uri.endsWith(".db") || uri.endsWith(".sqlite"));
    }

    static boolean isClickHouse(String uri) {
        return uri.startsWith(CLICKHOUSE);
    }
}
