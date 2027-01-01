package com.example.readings;

import dev.brokoli.task.Artifact;
import dev.brokoli.task.Default;
import dev.brokoli.task.Input;
import dev.brokoli.task.Row;
import dev.brokoli.task.Rows;
import dev.brokoli.task.Task;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;

public final class Orders {

    public @interface Nullable {
    }

    public record Order(long id, double amount) {
    }

    public record Parts(List<Order> orders, List<Order> refunds, @Nullable Rows rejected, byte[] archive, long count) {
    }

    private Orders() {
    }

    @Task
    public static Parts split(List<Order> payments) {
        return new Parts(payments.stream().filter(order -> order.amount() >= 0).toList(),
                payments.stream().filter(order -> order.amount() < 0).toList(), null,
                "payments".getBytes(StandardCharsets.UTF_8), payments.size());
    }

    @Task
    public static Rows report(List<Order> paid, @Input List<Order> returned, @Input long count, @Input Artifact file,
            @Input @Nullable Rows corrections, @Default("5") long limit) {
        return Rows.of(Row.of(Map.of("paid", paid.size(), "returned", returned.get(0).id(), "count", count,
                "file", file.sizeBytes(), "corrected", corrections != null, "limit", limit)));
    }

    @Task
    public static Rows size(Rows input) {
        return Rows.of(Row.of(Map.of("rows", input.size())));
    }
}
