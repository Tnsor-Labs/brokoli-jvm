package dev.brokoli.task;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Makes a parameter of a {@link Task} method an input, which comes from another node of the pipeline, and not a
 * parameter of the run. The type of the parameter says what the input is:
 *
 * <ul>
 * <li>{@link Rows} or a {@code List} of a record is rows;
 * <li>{@link Artifact} is a file, given as where it is and not as its content;
 * <li>{@code Map<String, Artifact>} is several files, by the name that the task before gave each of them;
 * <li>any other type that a task parameter can have, except {@code byte[]}, is one value, such as the {@code long}
 * that another task counted.
 * </ul>
 *
 * <p>An input of one value or one file fails the run when it gets several, which happens when the node before it runs
 * once per item. So does a {@code Map} when two of the files have the same name.
 *
 * <p>The first parameter is always an input, and needs the annotation only when it is not rows. A task with
 * one input has the input port {@code input}. In a task with several, each has the name of its parameter.
 *
 * <p>Every input has to get an edge, unless an annotation named {@code Nullable} marks its parameter: the task then
 * gets null when the input has no edge, and when the task before it left the value or the file out. Rows and a
 * {@code Map} of files that were left out are empty.
 *
 * <pre>{@code
 * @Task
 * public static Rows report(Rows paid, @Input Rows returned, @Input long count, @Default("5") long limit) {
 *     return Rows.of(Row.of(Map.of("paid", paid.size(), "returned", returned.size(), "count", count)));
 * }
 * }</pre>
 *
 * <p>Several inputs need a server v0.37.0 or newer.
 */
@Documented
@Retention(RetentionPolicy.CLASS)
@Target(ElementType.PARAMETER)
public @interface Input {
}
