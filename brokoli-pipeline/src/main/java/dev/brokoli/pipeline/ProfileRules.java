package dev.brokoli.pipeline;

import java.util.EnumSet;
import java.util.Optional;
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
                requireConcurrencyWithAnEffect(node, options.pagination());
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

    private static void requireConcurrencyWithAnEffect(String node, Optional<Pagination> pagination) {
        Optional<PaginationStrategy> strategy = pagination.map(Pagination::strategy);
        if (strategy.filter(RUN_SEVERAL_REQUESTS::contains).isEmpty()) {
            throw new PipelineException(node + ": the strict profile with "
                    + strategy.map(used -> "a " + used.irValue() + " pagination").orElse("no pagination")
                    + " fails every run, because its max concurrency has no effect there; use Pagination.offset or"
                    + " Pagination.numbered, or another profile");
        }
    }
}
