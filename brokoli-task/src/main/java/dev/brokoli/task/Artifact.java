package dev.brokoli.task;

import java.util.Objects;

/**
 * Where a file is that another node of the pipeline made. A {@link Task} gets one as an {@link Input}. To make a file,
 * a task returns its content as a {@code byte[]}, alone or in a record with a component for each output, and
 * {@link MediaType} says what it is. Several files are a {@code Map<String, byte[]>}, and the {@code Input} is then a
 * {@code Map<String, Artifact>}.
 *
 * @param uri where the file is stored, in the form the server gives it
 * @param mediaType what the file is, such as {@code text/csv}, or {@code application/octet-stream} when the task that
 *         made it does not say
 * @param sizeBytes the size of the file, in bytes
 * @param checksum the checksum of its content, such as {@code sha256:} and 64 hexadecimal digits
 */
public record Artifact(String uri, String mediaType, long sizeBytes, String checksum) {

    /**
     * Checks that no text is null and that the size is not negative.
     *
     * @param uri where the file is stored, in the form the server gives it
     * @param mediaType what the file is, such as {@code text/csv}
     * @param sizeBytes the size of the file, in bytes
     * @param checksum the checksum of its content
     * @throws NullPointerException if the URI, the media type or the checksum is null
     * @throws IllegalArgumentException if the size is negative
     */
    public Artifact {
        Objects.requireNonNull(uri, "uri");
        Objects.requireNonNull(mediaType, "mediaType");
        Objects.requireNonNull(checksum, "checksum");
        if (sizeBytes < 0) {
            throw new IllegalArgumentException("sizeBytes must not be negative, got " + sizeBytes);
        }
    }
}
