package dev.brokoli.pipeline;

/**
 * What a new run of a pipeline does while another run of it has not ended, as
 * {@link Pipeline.Builder#overlap(Overlap)} says.
 */
public enum Overlap {

    /**
     * It starts as well. What the server does unless told otherwise.
     */
    ALLOW("allow"),

    /**
     * It waits, and starts when the runs before it have ended, in the order in which they were asked for. For a
     * pipeline whose every run has its own work, such as one hour of data.
     */
    WAIT("wait"),

    /**
     * It does not run, and is in the history as blocked. For a pipeline whose next run does the work of the skipped
     * one anyway, such as a full refresh of a table.
     *
     * <p>A run whose work nothing else would do waits instead, as with {@link #WAIT}: a slice of a backfill, a
     * scheduled run of a pipeline that {@linkplain Pipeline.Builder#catchUp(boolean) catches up}, a retry, and a run
     * that a {@code call} of another pipeline started.
     */
    SKIP("skip");

    private final String irValue;

    Overlap(String irValue) {
        this.irValue = irValue;
    }

    String irValue() {
        return irValue;
    }
}
