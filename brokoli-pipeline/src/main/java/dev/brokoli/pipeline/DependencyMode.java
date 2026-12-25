package dev.brokoli.pipeline;

/**
 * What a {@link Dependency} on another pipeline does.
 */
public enum DependencyMode {

    /**
     * Holds this pipeline back: its run is blocked unless the last run of the other one ended as the dependency says.
     */
    GATE("gate"),

    /**
     * Starts this pipeline each time a run of the other one ends as the dependency says. It does not hold back a run
     * that is started in another way.
     */
    TRIGGER("trigger");

    private final String irValue;

    DependencyMode(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
