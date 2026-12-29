package com.example.readings;

import dev.brokoli.task.Effects;
import dev.brokoli.task.Rows;
import dev.brokoli.task.Task;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;

public final class Payments {

    private Payments() {
    }

    @Task(effects = Effects.NON_IDEMPOTENT)
    public static Rows payOnce(Rows input, String ledger) {
        payments(ledger, "paid");
        throw new IllegalStateException("the bank did not answer");
    }

    @Task(effects = Effects.IDEMPOTENT_WITH_KEY)
    public static Rows payWithKey(Rows input, String ledger) {
        if (payments(ledger, Effects.idempotencyKey()) == 1) {
            throw new IllegalStateException("the bank did not answer");
        }
        return input;
    }

    private static int payments(String ledger, String payment) {
        Path file = Path.of(ledger);
        try {
            Files.writeString(file, payment + "\n", StandardOpenOption.APPEND);
            return Files.readAllLines(file).size();
        } catch (IOException unwritable) {
            throw new UncheckedIOException(unwritable);
        }
    }
}
