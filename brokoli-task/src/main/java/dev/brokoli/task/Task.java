package dev.brokoli.task;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Marks a {@code public static} method as a Brokoli task.
 *
 * <p>The first parameter is the task's input and the return value is its output. Each is either
 * {@link Rows}, which leaves the row schema undeclared, or a {@code List} of a Java record, whose
 * components declare the row schema. Every other parameter is a task parameter, required unless it
 * carries {@link Default}. Run settings such as retries and timeouts belong to the task's node in
 * the pipeline, not to the task.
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
