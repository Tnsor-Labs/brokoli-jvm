package dev.brokoli.pipeline;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Another pipeline that a pipeline depends on, and how, for {@link Pipeline.Builder#dependsOn(Dependency...)}. A gate
 * holds the pipeline back, and a trigger starts it:
 *
 * <pre>{@code
 * Pipeline.builder("Report")
 *         .dependsOn("customers")
 *         .dependsOn(
 *                 Dependency.gate("rates").state(DependencyState.COMPLETED).within(Duration.ofHours(24)),
 *                 Dependency.trigger("orders"))
 * }</pre>
 *
 * <p>The other pipeline must be in the same workspace, and on the server before this one. A server older than 0.32.0
 * finds it only by the id the server gave it, and refuses its {@code pipeline_id} with "dependency pipeline not found".
 *
 * @param mode whether the dependency holds this pipeline back or starts it
 * @param pipelineId the id of the other pipeline
 * @param state how the other pipeline's run has to end, {@link DependencyState#SUCCEEDED} unless set
 * @param within how long ago the last run of the other pipeline may have ended, for a gate; any time unless set
 * @param whenPaused whether a trigger starts this pipeline while it is not enabled, {@code false} unless set
 */
public record Dependency(DependencyMode mode, String pipelineId, DependencyState state, Optional<Duration> within,
        boolean whenPaused) {

    private static final Duration LONGEST = Duration.ofDays(100 * 365);

    /**
     * Creates the dependency.
     *
     * @param mode whether the dependency holds this pipeline back or starts it
     * @param pipelineId the id of the other pipeline
     * @param state how the other pipeline's run has to end
     * @param within how long ago the last run of the other pipeline may have ended, if limited
     * @param whenPaused whether a trigger starts this pipeline while it is not enabled
     * @throws IllegalArgumentException if the id is empty; a trigger has a time limit, which the server does not read;
     *         a gate has {@code whenPaused}, which the server refuses; or the time limit is not positive, not a whole
     *         number of seconds or more than 36,500 days
     * @throws NullPointerException if a value is {@code null}
     */
    public Dependency {
        Objects.requireNonNull(mode, "mode");
        requirePipelineId(pipelineId);
        Objects.requireNonNull(state, "state");
        Objects.requireNonNull(within, "within");
        within.ifPresent(limit -> requireLimit(mode, pipelineId, limit));
        if (whenPaused && mode == DependencyMode.GATE) {
            throw new IllegalArgumentException("whenPaused is only for a trigger, but the dependency on " + pipelineId
                    + " is a gate, which never starts the pipeline");
        }
    }

    /**
     * A dependency that holds this pipeline back: a run is blocked, and does not start, unless the last run of the
     * other pipeline succeeded, or ended as {@link #state(DependencyState)} says. It is blocked too when the other
     * pipeline has no run yet.
     *
     * @param pipelineId the other pipeline's id, such as {@code "rates"}
     * @return the dependency
     * @throws IllegalArgumentException if the id is empty
     * @throws NullPointerException if the id is {@code null}
     */
    public static Dependency gate(String pipelineId) {
        return new Dependency(DependencyMode.GATE, pipelineId, DependencyState.SUCCEEDED, Optional.empty(), false);
    }

    /**
     * As {@link #gate(String)}, on a pipeline built here, by its id. The other pipeline is deployed on its own.
     *
     * @param pipeline the other pipeline
     * @return the dependency
     * @throws IllegalArgumentException if the pipeline's id is empty
     * @throws NullPointerException if the pipeline is {@code null}
     */
    public static Dependency gate(Pipeline pipeline) {
        return gate(pipeline.pipelineId());
    }

    /**
     * A dependency that starts this pipeline each time a run of the other one succeeds, or ends as
     * {@link #state(DependencyState)} says. It does not hold this pipeline back: a run started by hand or by the
     * schedule starts whatever the last run of the other one was.
     *
     * @param pipelineId the other pipeline's id, such as {@code "orders"}
     * @return the dependency
     * @throws IllegalArgumentException if the id is empty
     * @throws NullPointerException if the id is {@code null}
     */
    public static Dependency trigger(String pipelineId) {
        return new Dependency(DependencyMode.TRIGGER, pipelineId, DependencyState.SUCCEEDED, Optional.empty(), false);
    }

    /**
     * As {@link #trigger(String)}, on a pipeline built here, by its id. The other pipeline is deployed on its own.
     *
     * @param pipeline the other pipeline
     * @return the dependency
     * @throws IllegalArgumentException if the pipeline's id is empty
     * @throws NullPointerException if the pipeline is {@code null}
     */
    public static Dependency trigger(Pipeline pipeline) {
        return trigger(pipeline.pipelineId());
    }

    /**
     * This dependency with another way the other pipeline's run has to end.
     *
     * @param state how the run has to end
     * @return the new dependency
     * @throws NullPointerException if the state is {@code null}
     */
    public Dependency state(DependencyState state) {
        return new Dependency(mode, pipelineId, state, within, whenPaused);
    }

    /**
     * This gate with a limit on how long ago the last run of the other pipeline may have ended.
     *
     * @param within the limit, in whole seconds, such as {@code Duration.ofHours(24)}
     * @return the new dependency
     * @throws IllegalArgumentException if the dependency is a trigger, or the limit is not positive, not a whole
     *         number of seconds or more than 36,500 days, the server's limit
     * @throws NullPointerException if the limit is {@code null}
     */
    public Dependency within(Duration within) {
        return new Dependency(mode, pipelineId, state, Optional.of(Objects.requireNonNull(within, "within")),
                whenPaused);
    }

    /**
     * This trigger, set to start this pipeline also while it is not enabled, or not to. A server older than 0.31.0
     * starts a pipeline that is not enabled at every trigger, and refuses a pipeline with this set.
     *
     * @param whenPaused whether the trigger starts a pipeline that is not enabled
     * @return the new dependency
     * @throws IllegalArgumentException if it is set on a gate
     */
    public Dependency whenPaused(boolean whenPaused) {
        return new Dependency(mode, pipelineId, state, within, whenPaused);
    }

    static void requirePipelineId(String pipelineId) {
        if (Objects.requireNonNull(pipelineId, "pipelineId").isEmpty()) {
            throw new IllegalArgumentException("a dependency needs the id of the other pipeline");
        }
    }

    private static void requireLimit(DependencyMode mode, String pipelineId, Duration limit) {
        String named = "the time limit " + limit + " of the dependency on " + pipelineId;
        if (mode == DependencyMode.TRIGGER) {
            throw new IllegalArgumentException(named + " is only read for a gate, but the dependency is a trigger,"
                    + " which starts the pipeline as soon as a run of the other one ends");
        }
        if (limit.isNegative() || limit.isZero()) {
            throw new IllegalArgumentException(named + " is not positive");
        }
        if (limit.getNano() != 0) {
            throw new IllegalArgumentException(named + " is not a whole number of seconds, which the server takes");
        }
        if (limit.compareTo(LONGEST) > 0) {
            throw new IllegalArgumentException(named + " is more than " + LONGEST.toDays() + " days, the server's"
                    + " limit");
        }
    }
}
