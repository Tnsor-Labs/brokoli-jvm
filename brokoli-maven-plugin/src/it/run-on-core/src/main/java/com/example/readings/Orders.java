package com.example.readings;

import dev.brokoli.task.Artifact;
import dev.brokoli.task.Default;
import dev.brokoli.task.Input;
import dev.brokoli.task.MediaType;
import dev.brokoli.task.Row;
import dev.brokoli.task.Rows;
import dev.brokoli.task.Task;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

public final class Orders {

    public @interface Nullable {
    }

    public record Order(long id, double amount) {
    }

    public record Parts(List<Order> orders, List<Order> refunds, @Nullable Rows rejected,
            @MediaType("text/plain; charset=utf-8") byte[] archive, long count) {
    }

    public record Delay(long id, Duration late) {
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
                "file", file.mediaType(), "corrected", corrections != null, "limit", limit)));
    }

    @Task
    @MediaType("application/pdf")
    public static byte[] invoice(List<Order> payments) {
        return new byte[payments.size()];
    }

    @Task
    public static double total(List<Order> payments) {
        return payments.stream().mapToDouble(Order::amount).sum();
    }

    @Task
    public static Rows receipt(@Input Artifact invoice, @Input double total) {
        return Rows.of(Row.of(Map.of("type", invoice.mediaType(), "size", invoice.sizeBytes(), "total", total)));
    }

    @Task
    public static List<Delay> delays(List<Order> payments) {
        return payments.stream().map(order -> new Delay(order.id(), Duration.ofMillis(1500 * order.id()))).toList();
    }

    @Task
    public static Duration longest(List<Delay> delays) {
        return delays.stream().map(Delay::late).max(Comparator.naturalOrder()).orElse(Duration.ZERO);
    }

    @Task
    public static Rows size(Rows input) {
        return Rows.of(Row.of(Map.of("rows", input.size())));
    }
}
