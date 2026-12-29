package com.netscope.traffic;

import java.time.DayOfWeek;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.temporal.ChronoUnit;
import java.time.temporal.TemporalAdjusters;
import java.util.Objects;

/**
 * UTC bucket and period helpers. Calendar periods are anchored to UTC to keep aggregation
 * boundaries deterministic and free of local DST ambiguity.
 */
public final class TrafficUsageAggregator {
    private TrafficUsageAggregator() {}

    /** Hourly rollup bucket containing {@code at} (UTC). */
    public static Instant hourBucketStart(Instant at) {
        return Objects.requireNonNull(at, "at").truncatedTo(ChronoUnit.HOURS);
    }

    /** UTC day bucket containing {@code at}. */
    public static Instant dayBucketStart(Instant at) {
        return Objects.requireNonNull(at, "at").truncatedTo(ChronoUnit.DAYS);
    }

    public static Instant floorToBucket(Instant at, TrafficHistoryResolution resolution) {
        return resolution == TrafficHistoryResolution.HOUR ? hourBucketStart(at) : dayBucketStart(at);
    }

    public static Instant nextBucketStart(Instant bucketStart, TrafficHistoryResolution resolution) {
        return resolution == TrafficHistoryResolution.HOUR
                ? bucketStart.plus(Duration.ofHours(1))
                : bucketStart.plus(Duration.ofDays(1));
    }

    /** Inclusive current-period window in UTC. */
    public static TrafficTimeWindow window(TrafficPeriod period, Instant now) {
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(now, "now");
        ZonedDateTime utc = now.atZone(ZoneOffset.UTC);
        return switch (period) {
            case DAY -> new TrafficTimeWindow(
                    utc.toLocalDate().atStartOfDay(ZoneOffset.UTC).toInstant(),
                    utc.toLocalDate().plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().minusNanos(1));
            case WEEK -> {
                Instant start = utc.toLocalDate().with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
                        .atStartOfDay(ZoneOffset.UTC).toInstant();
                yield new TrafficTimeWindow(start, start.plus(Duration.ofDays(7)).minusNanos(1));
            }
            case MONTH -> {
                Instant start = utc.toLocalDate().withDayOfMonth(1)
                        .atStartOfDay(ZoneOffset.UTC).toInstant();
                Instant end = utc.toLocalDate().withDayOfMonth(1).plusMonths(1)
                        .atStartOfDay(ZoneOffset.UTC).toInstant().minusNanos(1);
                yield new TrafficTimeWindow(start, end);
            }
            case TOTAL -> new TrafficTimeWindow(Instant.EPOCH, now);
        };
    }

    public static Long sumNullable(Long left, Long right) {
        if (left == null) return right;
        if (right == null) return left;
        try {
            return Math.addExact(left, right);
        } catch (ArithmeticException exception) {
            return Long.MAX_VALUE;
        }
    }
}
