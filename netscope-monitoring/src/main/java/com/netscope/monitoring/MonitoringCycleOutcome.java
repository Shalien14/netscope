package com.netscope.monitoring;

/** Immutable summary of one completed device-monitoring cycle. */
public record MonitoringCycleOutcome(
        long cycleNumber,
        int devicesChecked,
        int statusTransitions
) {
    public MonitoringCycleOutcome {
        if (cycleNumber < 1) {
            throw new IllegalArgumentException("cycleNumber must be at least 1");
        }
        if (devicesChecked < 0) {
            throw new IllegalArgumentException("devicesChecked must not be negative");
        }
        if (statusTransitions < 0 || statusTransitions > devicesChecked) {
            throw new IllegalArgumentException(
                    "statusTransitions must be between 0 and devicesChecked");
        }
    }

    public boolean statusChanged() {
        return statusTransitions > 0;
    }
}
