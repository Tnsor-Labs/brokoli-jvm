package dev.brokoli.pipeline;

final class MigrateRules {

    private MigrateRules() {
    }

    static void requireAllowed(String name, Migrate options) {
        String node = IrFields.MIGRATE + " " + name;
        DatabaseWrites.requireWritable(node, "the target URI", options.targetUri(), options.mode());
        requireTargetThatMergesRows(node, options);
        if (options.mode() == WriteMode.UPSERT || options.sourceTable().isPresent()) {
            DatabaseWrites.requireDedup(node, "the target URI", options.targetUri(), options.dedupPolicy());
        }
        options.cursorColumn().ifPresent(column -> requireIncrementalUpsert(node, options, column));
        options.partition().ifPresent(partition -> requirePartitionedUpsert(node, options, partition));
        if (options.deletePolicy().isPresent() && options.keyColumns().isEmpty()) {
            throw new PipelineException(node + ": a delete policy needs key columns to tell rows apart; give them with"
                    + " upsert(\"id\")");
        }
    }

    private static void requireTargetThatMergesRows(String node, Migrate options) {
        if (DatabaseWrites.isClickHouse(options.targetUri())
                && (options.sourceTable().isPresent() || options.deletePolicy().isPresent())) {
            throw new PipelineException(node + ": " + (options.sourceTable().isPresent() ? "a cdc" : "a delete policy")
                    + " writes its rows with an upsert, and the target URI is a ClickHouse database, which has none");
        }
    }

    private static void requireIncrementalUpsert(String node, Migrate options, String column) {
        options.sourceTable().ifPresent(table -> {
            throw new PipelineException(node + ": a cdc reads the change log of " + table
                    + ", so it cannot have the cursor column " + column);
        });
        if (options.deletePolicy().isPresent()) {
            throw new PipelineException(node + ": a delete policy reads the whole source to see which rows left it,"
                    + " so it cannot have the cursor column " + column);
        }
        if (options.mode() != WriteMode.UPSERT) {
            throw new PipelineException(node + ": a copy with the cursor column " + column + " must be an upsert,"
                    + " because the rows at the last value are read again, but the mode is "
                    + options.mode().irValue() + "; give the key columns with upsert(\"id\")");
        }
    }

    private static void requirePartitionedUpsert(String node, Migrate options, MigratePartition partition) {
        if (options.cursorColumn().isPresent() || options.sourceTable().isPresent()
                || options.deletePolicy().isPresent()) {
            throw new PipelineException(node + ": a partitioned copy cannot have a cursor column, a cdc or a delete"
                    + " policy, which keep one state for the whole table");
        }
        if (options.mode() != WriteMode.UPSERT) {
            throw new PipelineException(node + ": a partitioned copy must be an upsert, so a"
                    + " retried range cannot duplicate rows, but the mode is " + options.mode().irValue()
                    + "; give the key columns with upsert(\"" + partition.column() + "\")");
        }
        if (options.keyColumns().stream().noneMatch(partition.column()::equalsIgnoreCase)) {
            throw new PipelineException(node + ": the partition column " + partition.column()
                    + " must be one of the key columns " + options.keyColumns());
        }
        if (options.createTable().orElse(false)) {
            throw new PipelineException(node + ": a partitioned copy writes into a table that"
                    + " already exists, so it cannot create the table");
        }
    }
}
