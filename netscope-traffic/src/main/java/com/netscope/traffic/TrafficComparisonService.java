package com.netscope.traffic;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Objects;

/** Compares current elapsed traffic with the equivalent elapsed window immediately before it. */
public final class TrafficComparisonService {
    private static final List<TrafficMeasurementScope> SCOPES = List.of(
            TrafficMeasurementScope.HOST_TRAFFIC,
            TrafficMeasurementScope.NETWORK_TOTAL,
            TrafficMeasurementScope.DEVICE,
            TrafficMeasurementScope.UNATTRIBUTED);

    private final TrafficQueryRepository repository;
    private final Clock clock;

    public TrafficComparisonService(TrafficQueryRepository repository, Clock clock) {
        this.repository = Objects.requireNonNull(repository, "repository");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    public TrafficPeriodComparison compare(TrafficPeriod period) {
        Objects.requireNonNull(period, "period");
        if (period == TrafficPeriod.TOTAL) {
            throw new IllegalArgumentException("period must be day, week, or month");
        }
        Instant now = clock.instant();
        TrafficComparisonWindows windows = windows(period, now);
        return new TrafficPeriodComparison(now, period, windows, SCOPES.stream()
                .map(scope -> compareScope(scope, windows))
                .toList());
    }

    static TrafficComparisonWindows windows(TrafficPeriod period, Instant now) {
        Objects.requireNonNull(period, "period");
        Objects.requireNonNull(now, "now");
        if (period == TrafficPeriod.TOTAL) throw new IllegalArgumentException("total has no previous period");
        TrafficTimeWindow fullCurrent = TrafficUsageAggregator.window(period, now);
        Instant currentStart = fullCurrent.fromInclusive();
        Duration elapsed = Duration.between(currentStart, now);
        Instant previousStart = switch (period) {
            case DAY -> currentStart.minus(Duration.ofDays(1));
            case WEEK -> currentStart.minus(Duration.ofDays(7));
            case MONTH -> currentStart.atZone(ZoneOffset.UTC).minusMonths(1).toInstant();
            case TOTAL -> throw new IllegalArgumentException("total has no previous period");
        };
        Instant previousEnd = previousStart.plus(elapsed);
        return new TrafficComparisonWindows(
                new TrafficTimeWindow(currentStart, now),
                new TrafficTimeWindow(previousStart, previousEnd),
                ZoneOffset.UTC.getId());
    }

    private TrafficComparisonScope compareScope(TrafficMeasurementScope scope,
                                                TrafficComparisonWindows windows) {
        TrafficAggregate current = aggregate(scope, windows.current());
        TrafficAggregate previous = aggregate(scope, windows.previous());
        boolean currentAvailable = current.hasMeasurements();
        boolean previousAvailable = previous.hasMeasurements();
        boolean comparable = currentAvailable && previousAvailable;
        return new TrafficComparisonScope(scope, currentAvailable, previousAvailable, current, previous,
                comparable ? difference(current.uploadBytes(), previous.uploadBytes()) : null,
                comparable ? difference(current.downloadBytes(), previous.downloadBytes()) : null,
                comparable ? percentage(current.uploadBytes(), previous.uploadBytes()) : null,
                comparable ? percentage(current.downloadBytes(), previous.downloadBytes()) : null,
                comparable ? "Both elapsed periods contain measured data."
                        : "Comparison is unavailable because one or both periods contain no measured data.");
    }

    private TrafficAggregate aggregate(TrafficMeasurementScope scope, TrafficTimeWindow window) {
        return scope == TrafficMeasurementScope.UNATTRIBUTED
                ? repository.aggregateUnattributed(window.fromInclusive(), window.toInclusive())
                : repository.aggregateScope(scope, window.fromInclusive(), window.toInclusive());
    }

    private static Long difference(Long current, Long previous) {
        return current == null || previous == null ? null : current - previous;
    }

    private static Double percentage(Long current, Long previous) {
        if (current == null || previous == null || previous == 0) return null;
        return ((double) current - previous) * 100.0 / previous;
    }
}
