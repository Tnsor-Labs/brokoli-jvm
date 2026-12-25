package dev.brokoli.pipeline;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Optional;

final class SourceFileRules {

    private static final String REFERENCE = "${";
    private static final String SLASH = "/";
    private static final String CURRENT = ".";
    private static final String PARENT = "..";
    private static final String WILDCARDS = "*?";

    private SourceFileRules() {
    }

    static void requireReadable(String name, SourceFile options, Optional<String> group) {
        String node = IrFields.SOURCE_FILE + " " + name + ": ";
        String path = options.path();
        if (options.pick().isPresent() && !path.isEmpty() && !path.contains(REFERENCE)) {
            requirePattern(node, path);
        }
        options.afterRead().ifPresent(afterRead -> {
            group.ifPresent(enclosing -> {
                throw new PipelineException(node + "it is in group " + enclosing + " and moves its file after the read,"
                        + " which the server refuses because each item would move the file; read the file outside the"
                        + " group");
            });
            requireAnotherDirectory(node, path, afterRead.moveTo().strip());
        });
    }

    private static void requirePattern(String node, String path) {
        String directory = directory(path);
        if (directory.equals(path)) {
            throw new PipelineException(node + "the path " + path + " ends in a slash; name the files to pick from,"
                    + " such as " + path + "*.csv");
        }
        if (directory.chars().anyMatch(character -> WILDCARDS.indexOf(character) >= 0)) {
            throw new PipelineException(node + "the path " + path + " has a wildcard in a directory, and only the file"
                    + " name can be a pattern");
        }
    }

    private static void requireAnotherDirectory(String node, String path, String moveTo) {
        if (path.isEmpty() || path.contains(REFERENCE) || moveTo.contains(REFERENCE)) {
            return;
        }
        if (clean(directory(path)).equals(clean(moveTo))) {
            throw new PipelineException(node + "the file cannot move to " + moveTo + " after the read, because that is"
                    + " the directory it is read from");
        }
    }

    private static String directory(String path) {
        return path.substring(0, path.lastIndexOf(SLASH) + 1);
    }

    private static String clean(String directory) {
        boolean rooted = directory.startsWith(SLASH);
        Deque<String> parts = new ArrayDeque<>();
        for (String part : directory.split(SLASH)) {
            if (part.isEmpty() || part.equals(CURRENT)) {
                continue;
            }
            if (!part.equals(PARENT)) {
                parts.addLast(part);
            } else if (!parts.isEmpty() && !parts.getLast().equals(PARENT)) {
                parts.removeLast();
            } else if (!rooted) {
                parts.addLast(part);
            }
        }
        return (rooted ? SLASH : "") + String.join(SLASH, parts);
    }
}
