package dev.brokoli.pipeline;

import java.util.EnumSet;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

final class ProfileRules {

    private static final Set<PaginationStrategy> RUN_SEVERAL_REQUESTS =
            EnumSet.of(PaginationStrategy.OFFSET, PaginationStrategy.NUMBERED);

    private ProfileRules() {
    }

    static void requireAllowed(String name, SourceApi options) {
        options.profile().ifPresent(profile -> {
            String node = IrFields.SOURCE_API + " " + name;
            requireOneRun(node, options.map(), profile.kind());
            if (profile.kind().isStrict()) {
                requireSettingsWithAnEffect(node, profile, options.pagination());
            }
        });
    }

    private static void requireOneRun(String node, Optional<NodeMap> map, ProfileKind kind) {
        if (map.isPresent()) {
            throw new PipelineException(node + ": a node that runs once per item cannot have the " + kind.irValue()
                    + " profile: a profile checkpoints, a checkpoint belongs to the node, and every item would"
                    + " overwrite it");
        }
    }

    private static void requireSettingsWithAnEffect(String node, ExecutionProfile profile,
            Optional<Pagination> pagination) {
        Pagination pages = pagination.orElseThrow(() -> new PipelineException(node + ": the strict profile needs a"
                + " pagination, because its checkpoint has no effect without one; add a pagination, or use another"
                + " profile"));
        int requestsAtOnce = requestsAtOnce(profile, pages);
        if (requestsAtOnce > 1 && !RUN_SEVERAL_REQUESTS.contains(pages.strategy())) {
            throw new PipelineException(node + ": the strict profile cannot run " + requestsAtOnce + " requests at once"
                    + " with a " + pages.strategy().irValue() + " pagination, because each request needs the response"
                    + " before it; use a max concurrency of 1, Pagination.offset or Pagination.numbered, or another"
                    + " profile");
        }
    }

    private static int requestsAtOnce(ExecutionProfile profile, Pagination pagination) {
        return pagination.execution().map(PageExecution::maxConcurrency).orElseGet(OptionalInt::empty)
                .orElseGet(() -> profile.execution().maxConcurrency().orElseThrow());
    }
}
