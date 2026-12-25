package dev.brokoli.pipeline;

/**
 * Which of the files a {@code source_file}'s path matches the node reads, as {@link SourceFile#pick(FilePick)} says.
 */
public enum FilePick {

    /**
     * The file modified last. Of two modified at the same time, the one whose name sorts last.
     */
    NEWEST("newest");

    private final String irValue;

    FilePick(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
