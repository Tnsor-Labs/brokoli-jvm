package dev.brokoli.pipeline;

/**
 * Who applies the changes an {@code apply_pipelines} node finds, as {@link ApplyPipelines#apply(ApplyMode)} says.
 */
public enum ApplyMode {

    /**
     * A person. A new pipeline is created paused, for someone to look at and enable, and a later change waits as a
     * change request. The default, as in the Python SDK.
     */
    REVIEW("review"),

    /**
     * The run, which creates and updates the pipelines itself.
     */
    AUTO("auto");

    private final String irValue;

    ApplyMode(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
