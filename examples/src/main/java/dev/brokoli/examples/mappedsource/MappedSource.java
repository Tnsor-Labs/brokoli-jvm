package dev.brokoli.examples.mappedsource;

import dev.brokoli.pipeline.DatasetRef;
import dev.brokoli.pipeline.NodeMap;
import dev.brokoli.pipeline.OnItemFailure;
import dev.brokoli.pipeline.Pipeline;
import dev.brokoli.pipeline.SinkDb;
import dev.brokoli.pipeline.SourceDb;

import java.util.List;

public final class MappedSource {

    private MappedSource() {
    }

    public static void main(String[] args) {
        Pipeline pipeline = Pipeline.builder("Customer Orders")
                .description("Runs one orders query per active customer and loads the rows into the warehouse.")
                .build();
        DatasetRef customers = pipeline.sourceDb("Customers", SourceDb.options()
                .connId("shop")
                .query("SELECT id FROM customers WHERE active"));
        DatasetRef orders = pipeline.sourceDb("Orders", SourceDb.options()
                .connId("shop")
                .query("SELECT * FROM orders WHERE customer_id = ${item.id}")
                .map(NodeMap.over(customers).key("id").maxParallel(8)
                        .onItemFailure(OnItemFailure.CONTINUE)));
        orders.then(pipeline.sinkDb("Load orders", SinkDb.options()
                .connId("warehouse")
                .table("orders")
                .upsert("id")
                .createTable(true)));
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
