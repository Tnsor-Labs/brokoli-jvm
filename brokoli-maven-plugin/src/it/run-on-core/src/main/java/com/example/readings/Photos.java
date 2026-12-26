package com.example.readings;

import dev.brokoli.task.Rows;
import dev.brokoli.task.Task;

import java.io.ByteArrayOutputStream;
import java.util.List;

public final class Photos {

    public record Photo(String sensor, byte[] photo) {
    }

    private Photos() {
    }

    @Task
    public static Rows reversed(Rows input) {
        return input.map(row -> row.with("photo", backwards(row.getBytes("photo"))));
    }

    @Task
    public static List<Photo> doubled(List<Photo> input) {
        return input.stream()
                .map(row -> new Photo(row.sensor(), twice(row.photo())))
                .toList();
    }

    private static byte[] backwards(byte[] bytes) {
        byte[] backwards = new byte[bytes.length];
        for (int i = 0; i < bytes.length; i++) {
            backwards[i] = bytes[bytes.length - 1 - i];
        }
        return backwards;
    }

    private static byte[] twice(byte[] bytes) {
        ByteArrayOutputStream twice = new ByteArrayOutputStream();
        twice.writeBytes(bytes);
        twice.writeBytes(bytes);
        return twice.toByteArray();
    }
}
