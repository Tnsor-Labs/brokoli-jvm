package com.example.readings;

import dev.brokoli.task.Effects;
import dev.brokoli.task.Rows;
import dev.brokoli.task.Task;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public final class Payments {

    private Payments() {
    }

    @Task(effects = Effects.NON_IDEMPOTENT)
    public static Rows payOnce(Rows input, String ledger) throws IOException {
        payments(ledger, "paid");
        throw new IOException("the bank did not answer");
    }

    @Task(effects = Effects.IDEMPOTENT_WITH_KEY)
    public static Rows payWithKey(Rows input, String ledger) throws IOException {
        if (payments(ledger, Effects.idempotencyKey()) == 1) {
            throw new IOException("the bank did not answer");
        }
        return input;
    }

    private static int payments(String ledger, String payment) throws IOException {
        Path file = Path.of(ledger);
        Files.writeString(file, payment + "\n", StandardOpenOption.APPEND);
        return Files.readAllLines(file).size();
    }
}
