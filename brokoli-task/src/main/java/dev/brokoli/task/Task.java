package dev.brokoli.task;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a {@code public static} method as a Brokoli task.
 *
 * <p>The first parameter is the task's input, {@link Rows} or a {@code List} of a Java record, and
 * the return value is its output. Every other parameter is a task parameter, required unless it
 * carries {@link Default}, or one more input if it carries {@link Input}. Run settings such as
 * retries and timeouts belong to the task's node in the pipeline, not to the task.
 *
 * <p>The type of the output says what it is:
 *
 * <ul>
 * <li>{@link Rows}, which leaves the row schema undeclared, or a {@code List} of a Java record, whose
 * components declare the row schema, is rows;
 * <li>{@code byte[]} is a file, and {@link MediaType} says of which kind;
 * <li>{@code Map<String, byte[]>} is several files, each with its name;
 * <li>any other type that a task parameter can have, except a record, is one value. A {@code String}
 * is a value too, and not a file.
 * </ul>
 *
 * <p>A task that returns a {@code Duration}, in a row or as a value, needs a server v0.40.0 or newer.
 * An older one fails it in every run.
 *
 * <p>Another task takes a file, several files or a value as its {@link Input}. The server refuses them
 * in a node that reads rows, such as a sink or a transform.
 *
 * <p>A task with several outputs returns a record, whose components are the outputs. Each has the
 * name of its component, and its type says what it is, as above. A record as the type of a component
 * is one value.
 *
 * <p>An output is left out by returning null for it, which only a component with an annotation named
 * {@code Nullable} may be: the node after it then gets no rows or files, or null for a value or a
 * file.
 * Several outputs need a server v0.37.0 or newer.
 *
 * <pre>{@code
 * public record Parts(List<Order> orders, Rows refunds, byte[] archive, long count) {
 * }
 *
 * @Task
 * public static Parts split(Rows input) {
 *     ...
 * }
 * }</pre>
 *
 * <p>The method may declare any exception. When it throws one, the task fails with the exception's
 * class, message and stack trace as the error, and the server retries it as the task's node says.
 *
 * <pre>{@code
 * public final class Scores {
 *
 *     @Task(name = "Daily Rollup")
 *     public static Rows dailyRollup(Rows input, @Default("0.5") double threshold) {
 *         return input.filter(row -> row.getDouble("score") >= threshold);
 *     }
 * }
 * }</pre>
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.METHOD)
public @interface Task {

    /**
     * The task's display name. When empty, the name is the method name split into words and
     * title-cased, so {@code dailyRollup} becomes {@code Daily Rollup}. An acronym is a word like any other:
     * {@code parseHTTPResponse} becomes {@code Parse Http Response}. A name given here is kept as it is written.
     *
     * @return the display name, or an empty string to take it from the method name
     */
    String name() default "";

    /**
     * What the task does besides returning its output, and so whether the server may start it again in the same run.
     * A task that changes another system, such as one that makes a payment, says
     * {@link Effects#IDEMPOTENT_WITH_KEY} or {@link Effects#NON_IDEMPOTENT}.
     *
     * @return the effects, {@link Effects#PURE} when the task does not say
     */
    Effects effects() default Effects.PURE;
}
