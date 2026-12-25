package dev.brokoli.pipeline;

import java.util.List;
import java.util.Objects;

/**
 * What happens to the file a {@code source_file} read, once every node of the run has succeeded:
 *
 * <pre>{@code
 * AfterRead.moveTo("archive/")
 * }</pre>
 *
 * @param moveTo the directory the file moves to, written the way the node's path is
 */
public record AfterRead(String moveTo) {

    private static final String SLASH = "/";
    private static final String PARENT = "..";

    /**
     * Creates the value.
     *
     * @param moveTo the directory the file moves to
     * @throws IllegalArgumentException if the directory is blank or has a {@code ..} part, which the server refuses
     * @throws NullPointerException if the directory is {@code null}
     */
    public AfterRead {
        Objects.requireNonNull(moveTo, "moveTo");
        if (moveTo.isBlank()) {
            throw new IllegalArgumentException("the directory \"" + moveTo + "\" the file moves to is blank");
        }
        if (List.of(moveTo.strip().split(SLASH)).contains(PARENT)) {
            throw new IllegalArgumentException("the directory " + moveTo + " the file moves to has a .. part, which the"
                    + " server refuses");
        }
    }

    /**
     * The file moves to a directory, which the server creates if it is not there. A file of that name in the
     * directory is not replaced: the moved file gets the run's id in its name.
     *
     * @param directory the directory, such as {@code "archive/"}, written the way the node's path is
     * @return the value
     * @throws IllegalArgumentException if the directory is blank or has a {@code ..} part, which the server refuses
     * @throws NullPointerException if the directory is {@code null}
     */
    public static AfterRead moveTo(String directory) {
        return new AfterRead(directory);
    }
}
