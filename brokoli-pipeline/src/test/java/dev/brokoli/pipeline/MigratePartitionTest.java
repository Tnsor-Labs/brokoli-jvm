package dev.brokoli.pipeline;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.OptionalInt;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MigratePartitionTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    void writesTheColumnTheStrategyTheBoundariesAndTheMaxParallelInThePythonSdksOrder() {
        assertThat(partition(MigratePartition.numeric("id", 0, 1_000_000, 2_000_000))).isEqualTo("""
                {"column":"id","strategy":"numeric","boundaries":[0,1000000,2000000]}""");
        assertThat(partition(MigratePartition.date("updated_at", "2026-01-01T00:00:00.000Z",
                "2026-02-01T00:00:00Z").maxParallel(8))).isEqualTo("""
                {"column":"updated_at","strategy":"date","boundaries":["2026-01-01T00:00:00.000Z",\
                "2026-02-01T00:00:00Z"],"max_parallel":8}""");
        assertThat(MigratePartition.numeric("score", 0, 0.5, 1).boundaries()).containsExactly(0.0, 0.5, 1.0);
        assertThat(MigratePartition.numeric("id", 0, 10).boundaries()).containsExactly(0L, 10L);
    }

    @Test
    void writesATimeAsThePythonSdkWritesADatetime() {
        assertThat(MigratePartition.date("updated_at",
                OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC),
                OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.ofHoursMinutes(-3, -30)),
                OffsetDateTime.of(2026, 1, 1, 8, 30, 15, 250_000_000, ZoneOffset.ofHours(2))).boundaries())
                .containsExactly("2026-01-01T00:00:00+00:00", "2026-01-01T00:00:00-03:30",
                        "2026-01-01T08:30:15.250000+02:00");
        assertThat(MigratePartition.date("updated_at", Instant.parse("2026-06-30T23:59:59.000001Z"),
                Instant.parse("2026-07-01T00:00:00Z"), Instant.parse("2026-07-01T00:00:00.000000001Z")).boundaries())
                .containsExactly("2026-06-30T23:59:59.000001+00:00", "2026-07-01T00:00:00+00:00",
                        "2026-07-01T00:00:00.000000001+00:00");
    }

    @Test
    void refusesATimeRfc3339CannotWrite() {
        OffsetDateTime later = OffsetDateTime.of(2026, 2, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        assertThatThrownBy(() -> MigratePartition.date("updated_at",
                OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.ofHoursMinutesSeconds(5, 30, 15)), later))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the boundary 2026-01-01T00:00+05:30:15 has no RFC 3339 form: it is written"
                        + " 2026-01-01T00:00:00+05:30:15");
        assertThatThrownBy(() -> MigratePartition.date("updated_at", Instant.parse("+10000-01-01T00:00:00Z"),
                Instant.parse("+10001-01-01T00:00:00Z")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageStartingWith("the boundary +10000-01-01T00:00Z has no RFC 3339 form");
    }

    @Test
    void refusesAColumnThatIsNotASimpleSqlIdentifier() {
        for (String column : List.of("1id", "order-id", "order id", "orders.id", "")) {
            assertThatThrownBy(() -> MigratePartition.numeric(column, 0, 10))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the partition column " + column + " is not a simple SQL identifier: letters,"
                            + " digits and underscores, not starting with a digit");
        }
        assertThat(MigratePartition.numeric("_order_id2", 0, 10).column()).isEqualTo("_order_id2");
    }

    @Test
    void refusesFewerThanTwoBoundariesOrBoundariesThatDoNotStrictlyIncrease() {
        assertThatThrownBy(() -> MigratePartition.numeric("id", 1L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("a partition needs at least two boundaries, but has 1");
        assertThatThrownBy(() -> MigratePartition.numeric("id", 0, 10, 10))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the boundaries [0, 10, 10] do not strictly increase: 10 follows 10");
        assertThatThrownBy(() -> MigratePartition.numeric("score", 0.5, 0.25))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the boundaries [0.5, 0.25] do not strictly increase: 0.25 follows 0.5");
        assertThatThrownBy(() -> MigratePartition.date("updated_at", "2026-01-01T00:00:00Z",
                "2026-01-01T01:00:00+02:00"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the boundaries [2026-01-01T00:00:00Z, 2026-01-01T01:00:00+02:00] do not strictly"
                        + " increase: 2026-01-01T01:00:00+02:00 follows 2026-01-01T00:00:00Z");
        assertThat(new MigratePartition("id", PartitionStrategy.NUMERIC, List.of(9_007_199_254_740_992L,
                9_007_199_254_740_993L), OptionalInt.empty()).boundaries()).hasSize(2);
        assertThat(new MigratePartition("id", PartitionStrategy.NUMERIC, List.of(1L, 1.5), OptionalInt.empty())
                .boundaries()).containsExactly(1L, 1.5);
    }

    @Test
    void refusesABoundaryTheServerCannotRead() {
        for (double number : new double[] {Double.NaN, Double.POSITIVE_INFINITY}) {
            assertThatThrownBy(() -> MigratePartition.numeric("score", 0, number))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the boundary " + number + " of a numeric partition is not a Long or a finite"
                            + " Double");
        }
        assertThatThrownBy(() -> new MigratePartition("id", PartitionStrategy.NUMERIC, List.of(1, 2),
                OptionalInt.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the boundary 1 of a numeric partition is not a Long or a finite Double");
        assertThatThrownBy(() -> new MigratePartition("id", PartitionStrategy.DATE, List.of(1L, 2L),
                OptionalInt.empty()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("the boundary 1 of a date partition is not an RFC 3339 timestamp such as"
                        + " 2026-01-01T00:00:00Z");
        for (String text : List.of("2026-01-01", "2026-01-01 00:00:00Z", "2026-01-01T00:00:00", "2026-01-01T00:00Z",
                "2026-01-01t00:00:00Z", "2026-01-01T00:00:00z", "2026-02-30T00:00:00Z", "2026-01-01T24:00:00Z",
                "2026-01-01T00:00:00+0200", "2026-01-01T00:00:00.Z", "2026-01-01T00:00:00+02:00:30")) {
            assertThatThrownBy(() -> MigratePartition.date("updated_at", text, "2027-01-01T00:00:00Z"))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the boundary " + text + " of a date partition is not an RFC 3339 timestamp such as"
                            + " 2026-01-01T00:00:00Z");
        }
        assertThat(MigratePartition.date("updated_at", "2026-01-01T00:00:00.123456789-03:30",
                "2026-12-31T23:59:59+14:00").boundaries()).hasSize(2);
    }

    @Test
    void refusesAMaxParallelOutsideOneToSixtyFour() {
        MigratePartition partition = MigratePartition.numeric("id", 0, 10);
        for (int parallel : new int[] {0, -1, 65}) {
            assertThatThrownBy(() -> partition.maxParallel(parallel))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessage("the max parallel " + parallel + " is not between 1 and 64");
        }
        assertThat(partition.maxParallel(1).maxParallel()).hasValue(1);
        assertThat(partition.maxParallel(64).maxParallel()).hasValue(64);
    }

    @Test
    void refusesANullValue() {
        assertThatThrownBy(() -> MigratePartition.numeric(null, 0, 10))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("column");
        assertThatThrownBy(() -> MigratePartition.numeric("id", (long[]) null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("boundaries");
        assertThatThrownBy(() -> MigratePartition.date("updated_at", (OffsetDateTime) null,
                OffsetDateTime.of(2026, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC)))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("boundary");
        assertThatThrownBy(() -> MigratePartition.date("updated_at", (Instant) null, Instant.EPOCH))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("boundary");
        assertThatThrownBy(() -> Migrate.options().partition(null))
                .isInstanceOf(NullPointerException.class)
                .hasMessage("partition");
    }

    private static String partition(MigratePartition partition) {
        Pipeline p = Pipeline.builder("Copy").build();
        p.migrate("Copy", Migrate.options().sourceConnId("oltp").targetConnId("dwh").query("SELECT 1").table("t")
                .upsert(partition.column()).partition(partition));
        assertThat(CoreSchema.pipelineErrors(p.toJson())).isEmpty();
        return JSON.readTree(p.toJson()).path("nodes").get(0).path("config").path("partition").toString();
    }
}
