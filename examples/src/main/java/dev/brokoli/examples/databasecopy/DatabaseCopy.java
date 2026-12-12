package dev.brokoli.examples.databasecopy;

import dev.brokoli.pipeline.Migrate;
import dev.brokoli.pipeline.Pipeline;

import java.util.List;

public final class DatabaseCopy {

    private DatabaseCopy() {
    }

    public static void main(String[] args) {
        Pipeline pipeline = Pipeline.builder("Daily Orders Copy")
                .description("Copies the orders changed in the last day from the shop database to the warehouse.")
                .schedule("0 2 * * *")
                .build();
        pipeline.migrate("Copy orders", Migrate.options()
                .sourceConnId("shop")
                .targetConnId("warehouse")
                .query("SELECT * FROM orders WHERE updated_at >= CURRENT_DATE - INTERVAL '1 day'")
                .table("orders_daily")
                .upsert("id")
                .chunkSize(1000));
        print(pipeline);
    }

    private static void print(Pipeline pipeline) {
        List<String> problems = pipeline.validate();
        if (!problems.isEmpty()) {
            throw new IllegalStateException(String.join(System.lineSeparator(), problems));
        }
        System.out.println(pipeline.render());
        System.out.println("digest: " + pipeline.digest());
    }
}
