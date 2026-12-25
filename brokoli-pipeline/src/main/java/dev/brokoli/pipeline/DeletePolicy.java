package dev.brokoli.pipeline;

/**
 * What a run of a {@code migrate} does with a row that left the source, as
 * {@link Migrate#deletePolicy(DeletePolicy)} says.
 */
public enum DeletePolicy {

    /**
     * The row stays, with the time in its {@code __brokoli_deleted_at} column.
     */
    SOFT_DELETE("soft_delete");

    private final String irValue;

    DeletePolicy(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
