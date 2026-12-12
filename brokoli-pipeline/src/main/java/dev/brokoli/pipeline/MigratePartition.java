package dev.brokoli.pipeline;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.regex.Pattern;

/**
 * The partition of a {@code migrate} node, which splits the copy into ranges of one column that the server copies
 * in parallel and retries on its own: each range runs from one boundary up to the next. Start from the factory of
 * the strategy:
 *
 * <pre>{@code
 * MigratePartition.numeric("id", 0, 1_000_000, 2_000_000).maxParallel(4)
 * MigratePartition.date("updated_at", "2026-01-01T00:00:00Z", "2026-02-01T00:00:00Z")
 * }</pre>
 *
 * <p>A date boundary given as text is written as given; an {@link OffsetDateTime} or an {@link Instant} is written
 * as the Python SDK writes a {@code datetime} with a time zone, such as {@code 2026-01-01T00:00:00+00:00}, with the
 * fraction of a second only when it is not zero. The server copies with up to 4 ranges at once unless
 * {@link #maxParallel(int)} says otherwise. A partitioned copy must be an upsert whose key columns hold the
 * partition column, into a table that already exists, so a retried range cannot duplicate rows.
 *
 * @param column the column the ranges are made of
 * @param strategy what the boundaries are
 * @param boundaries the boundaries, in increasing order: a {@link Long} or a {@link Double} for a numeric
 *        partition, the RFC 3339 text for a date partition
 * @param maxParallel how many ranges the server copies at once, unless empty
 */
public record MigratePartition(String column, PartitionStrategy strategy, List<Object> boundaries,
        OptionalInt maxParallel) {

    private static final Pattern IDENTIFIER = Pattern.compile("[A-Za-z_][A-Za-z0-9_]*");
    private static final Pattern RFC_3339 =
            Pattern.compile("\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(\\.\\d{1,9})?(Z|[+-]\\d{2}:\\d{2})");
    private static final DateTimeFormatter PYTHON_DATE_TIME = DateTimeFormatter.ofPattern("uuuu-MM-dd'T'HH:mm:ss");
    private static final String PYTHON_UTC = "+00:00";
    private static final int NANOS_PER_MICRO = 1_000;
    private static final int MIN_BOUNDARIES = 2;
    private static final int MIN_PARALLEL = 1;
    private static final int MAX_PARALLEL = 64;

    /**
     * Creates the partition, with a copy of the boundaries.
     *
     * @param column the column
     * @param strategy what the boundaries are
     * @param boundaries the boundaries
     * @param maxParallel how many ranges run at once, if set
     * @throws IllegalArgumentException if the column is not a simple SQL identifier, there are fewer than two
     *         boundaries, a boundary is not a {@link Long} or a finite {@link Double} for a numeric partition or not
     *         RFC 3339 text for a date partition, the boundaries do not strictly increase, or the max parallel is not
     *         between 1 and 64
     * @throws NullPointerException if a value, or a boundary, is {@code null}
     */
    public MigratePartition {
        Objects.requireNonNull(column, "column");
        Objects.requireNonNull(strategy, "strategy");
        boundaries = List.copyOf(boundaries);
        Objects.requireNonNull(maxParallel, "maxParallel");
        if (!IDENTIFIER.matcher(column).matches()) {
            throw new IllegalArgumentException("the partition column " + column + " is not a simple SQL identifier:"
                    + " letters, digits and underscores, not starting with a digit");
        }
        if (boundaries.size() < MIN_BOUNDARIES) {
            throw new IllegalArgumentException("a partition needs at least two boundaries, but has "
                    + boundaries.size());
        }
        boundaries.forEach(boundary -> requireBoundary(strategy, boundary));
        for (int i = 1; i < boundaries.size(); i++) {
            if (compare(strategy, boundaries.get(i - 1), boundaries.get(i)) >= 0) {
                throw new IllegalArgumentException("the boundaries " + boundaries + " do not strictly increase: "
                        + boundaries.get(i) + " follows " + boundaries.get(i - 1));
            }
        }
        maxParallel.ifPresent(parallel -> {
            if (parallel < MIN_PARALLEL || parallel > MAX_PARALLEL) {
                throw new IllegalArgumentException("the max parallel " + parallel + " is not between 1 and 64");
            }
        });
    }

    /**
     * A partition whose boundaries are whole numbers.
     *
     * @param column the column, such as {@code "id"}
     * @param boundaries the boundaries, such as {@code 0, 1_000_000, 2_000_000}
     * @return the partition
     */
    public static MigratePartition numeric(String column, long... boundaries) {
        Objects.requireNonNull(boundaries, "boundaries");
        return new MigratePartition(column, PartitionStrategy.NUMERIC,
                Arrays.stream(boundaries).<Object>mapToObj(Long::valueOf).toList(), OptionalInt.empty());
    }

    /**
     * A partition whose boundaries are numbers that may have a fraction.
     *
     * @param column the column, such as {@code "score"}
     * @param boundaries the boundaries, such as {@code 0, 0.5, 1}
     * @return the partition
     */
    public static MigratePartition numeric(String column, double... boundaries) {
        Objects.requireNonNull(boundaries, "boundaries");
        return new MigratePartition(column, PartitionStrategy.NUMERIC,
                Arrays.stream(boundaries).<Object>mapToObj(Double::valueOf).toList(), OptionalInt.empty());
    }

    /**
     * A partition whose boundaries are RFC 3339 timestamps, written as given.
     *
     * @param column the column, such as {@code "updated_at"}
     * @param boundaries the boundaries, such as {@code "2026-01-01T00:00:00Z"}
     * @return the partition
     */
    public static MigratePartition date(String column, String... boundaries) {
        Objects.requireNonNull(boundaries, "boundaries");
        return new MigratePartition(column, PartitionStrategy.DATE, List.of((Object[]) boundaries),
                OptionalInt.empty());
    }

    /**
     * A partition whose boundaries are times with an offset, written as the Python SDK writes a {@code datetime}.
     *
     * @param column the column, such as {@code "updated_at"}
     * @param boundaries the boundaries
     * @return the partition
     * @throws IllegalArgumentException if a boundary's year has more than four digits or its offset has seconds,
     *         which RFC 3339 cannot write
     */
    public static MigratePartition date(String column, OffsetDateTime... boundaries) {
        Objects.requireNonNull(boundaries, "boundaries");
        List<Object> texts = new ArrayList<>();
        for (OffsetDateTime boundary : boundaries) {
            texts.add(isoformat(Objects.requireNonNull(boundary, "boundary")));
        }
        return new MigratePartition(column, PartitionStrategy.DATE, texts, OptionalInt.empty());
    }

    /**
     * A partition whose boundaries are instants, written as the Python SDK writes a {@code datetime} in UTC.
     *
     * @param column the column, such as {@code "updated_at"}
     * @param boundaries the boundaries
     * @return the partition
     * @throws IllegalArgumentException if a boundary's year has more than four digits, which RFC 3339 cannot write
     */
    public static MigratePartition date(String column, Instant... boundaries) {
        Objects.requireNonNull(boundaries, "boundaries");
        OffsetDateTime[] times = new OffsetDateTime[boundaries.length];
        for (int i = 0; i < boundaries.length; i++) {
            times[i] = Objects.requireNonNull(boundaries[i], "boundary").atOffset(ZoneOffset.UTC);
        }
        return date(column, times);
    }

    /**
     * This partition with how many ranges the server copies at once.
     *
     * @param maxParallel the number of ranges, 1 to 64
     * @return the new partition
     */
    public MigratePartition maxParallel(int maxParallel) {
        return new MigratePartition(column, strategy, boundaries, OptionalInt.of(maxParallel));
    }

    private static String isoformat(OffsetDateTime time) {
        StringBuilder text = new StringBuilder(PYTHON_DATE_TIME.format(time));
        int nanos = time.getNano();
        if (nanos % NANOS_PER_MICRO == 0 && nanos != 0) {
            text.append(String.format(Locale.ROOT, ".%06d", nanos / NANOS_PER_MICRO));
        } else if (nanos != 0) {
            text.append(String.format(Locale.ROOT, ".%09d", nanos));
        }
        text.append(time.getOffset().equals(ZoneOffset.UTC) ? PYTHON_UTC : time.getOffset().getId());
        if (!isRfc3339(text.toString())) {
            throw new IllegalArgumentException("the boundary " + time + " has no RFC 3339 form: it is written "
                    + text);
        }
        return text.toString();
    }

    private static void requireBoundary(PartitionStrategy strategy, Object boundary) {
        boolean valid = switch (strategy) {
            case NUMERIC -> boundary instanceof Long || boundary instanceof Double number && Double.isFinite(number);
            case DATE -> boundary instanceof String text && isRfc3339(text);
        };
        if (!valid) {
            throw new IllegalArgumentException("the boundary " + boundary + " of a " + strategy.irValue()
                    + " partition is not " + (strategy == PartitionStrategy.NUMERIC ? "a Long or a finite Double"
                    : "an RFC 3339 timestamp such as 2026-01-01T00:00:00Z"));
        }
    }

    private static boolean isRfc3339(String text) {
        if (!RFC_3339.matcher(text).matches()) {
            return false;
        }
        try {
            OffsetDateTime.parse(text);
            return true;
        } catch (DateTimeException invalid) {
            return false;
        }
    }

    private static int compare(PartitionStrategy strategy, Object left, Object right) {
        return switch (strategy) {
            case NUMERIC -> exact(left).compareTo(exact(right));
            case DATE -> OffsetDateTime.parse((String) left).toInstant()
                    .compareTo(OffsetDateTime.parse((String) right).toInstant());
        };
    }

    private static BigDecimal exact(Object number) {
        return number instanceof Long whole ? BigDecimal.valueOf(whole) : new BigDecimal((Double) number);
    }
}
