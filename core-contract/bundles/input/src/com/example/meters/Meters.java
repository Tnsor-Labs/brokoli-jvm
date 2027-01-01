package com.example.meters;

import dev.brokoli.task.Task;
import java.util.List;

public final class Meters {

    public record Meter(String id, long kwh) {
    }

    @Task
    public static List<Meter> check(List<Meter> input) {
        return input;
    }
}
