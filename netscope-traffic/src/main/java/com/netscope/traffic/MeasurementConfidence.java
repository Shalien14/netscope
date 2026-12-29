package com.netscope.traffic;

/**
 * Quality of a traffic measurement or attribution. Confidence is separate from
 * {@link TrafficValueKind} and must never be raised just to make totals reconcile.
 */
public enum MeasurementConfidence {
    UNKNOWN(0),
    LOW(1),
    MEDIUM(2),
    HIGH(3);

    private final int rank;

    MeasurementConfidence(int rank) {
        this.rank = rank;
    }

    public int rank() {
        return rank;
    }

    /** Returns the lower-quality of two confidences (the "worst" one). */
    public static MeasurementConfidence worst(MeasurementConfidence left, MeasurementConfidence right) {
        if (left == null) return right == null ? UNKNOWN : right;
        if (right == null) return left;
        return left.rank <= right.rank ? left : right;
    }

    /** Returns the lower-quality of two confidences. */
    public static MeasurementConfidence worst(MeasurementConfidence left, MeasurementConfidence right, MeasurementConfidence... more) {
        MeasurementConfidence result = worst(left, right);
        for (MeasurementConfidence candidate : more) {
            result = worst(result, candidate);
        }
        return result;
    }

    public static MeasurementConfidence fromRank(int rank) {
        for (MeasurementConfidence value : values()) {
            if (value.rank == rank) return value;
        }
        return UNKNOWN;
    }

    /** Only HIGH and MEDIUM attribution confidence is considered reliable enough for device usage. */
    public boolean isReliableForAttribution() {
        return this == HIGH || this == MEDIUM;
    }
}
