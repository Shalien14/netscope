package com.netscope.monitoring;

import java.util.List;
import java.util.Objects;

public record NetworkQualityAssessment(
        NetworkQuality quality,
        List<String> findings
) {

    public NetworkQualityAssessment {
        Objects.requireNonNull(quality, "quality");
        Objects.requireNonNull(findings, "findings");
        findings = List.copyOf(findings);
        if (findings.stream().anyMatch(Objects::isNull)) {
            throw new IllegalArgumentException("findings must not contain null");
        }
    }

    public static NetworkQualityAssessment unknown() {
        return new NetworkQualityAssessment(NetworkQuality.UNKNOWN,
                List.of("insufficient successful measurements"));
    }
}
