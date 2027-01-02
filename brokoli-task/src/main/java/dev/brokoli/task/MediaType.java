package dev.brokoli.task;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Says what kind of file a {@link Task} returns. It goes on a method that returns a {@code byte[]}, or on a
 * {@code byte[]} component of the record of outputs:
 *
 * <pre>{@code
 * public record Parts(List<Order> orders, @MediaType("text/csv") byte[] archive) {
 * }
 *
 * @Task
 * @MediaType("application/pdf")
 * public static byte[] invoice(Rows orders) {
 *     ...
 * }
 * }</pre>
 *
 * <p>The server stores the file with this media type, and the task that gets the file reads it in
 * {@link Artifact#mediaType()}. A file without the annotation is stored as {@code application/octet-stream}. The
 * server does not check that the content is of this type.
 *
 * <p>On a {@code Map<String, byte[]>} it goes for each of the files. That needs a server v0.40.1 or newer: an older
 * one fails the task in every run.
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target({ElementType.METHOD, ElementType.RECORD_COMPONENT})
public @interface MediaType {

    /**
     * The media type, as in RFC 6838, such as {@code "application/pdf"} or {@code "text/csv; charset=utf-8"}. Any
     * other text is a compile error.
     *
     * @return the media type
     */
    String value();
}
