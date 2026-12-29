package com.netscope.traffic;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Immutable identity evidence; it is not itself a confirmed device identity. */
public record TrafficIdentityEvidence(
        UUID netScopeDeviceId,
        String sourceId,
        String sourceReportedDeviceId,
        String ipAddress,
        String macAddress,
        String networkId,
        String segmentId,
        Instant observedAt,
        Instant validFrom,
        Instant validUntil,
        String evidenceSource,
        String provenance,
        MeasurementConfidence confidence,
        boolean trustedSourceReportedIdentity
) {
    public TrafficIdentityEvidence {
        if (sourceId == null || sourceId.isBlank()) throw new IllegalArgumentException("sourceId must not be blank");
        ipAddress = TrafficCounterSnapshot.normalizeIp(ipAddress);
        macAddress = TrafficCounterSnapshot.normalizeMac(macAddress);
        if ((netScopeDeviceId == null && (sourceReportedDeviceId == null || sourceReportedDeviceId.isBlank())
                && ipAddress == null && macAddress == null)) {
            throw new IllegalArgumentException("identity evidence requires an identity value");
        }
        if (sourceReportedDeviceId != null && sourceReportedDeviceId.isBlank()) sourceReportedDeviceId = null;
        if (networkId == null || networkId.isBlank()) throw new IllegalArgumentException("networkId must not be blank");
        if (segmentId == null || segmentId.isBlank()) throw new IllegalArgumentException("segmentId must not be blank");
        Objects.requireNonNull(observedAt, "observedAt");
        Objects.requireNonNull(validFrom, "validFrom");
        if (validUntil != null && validUntil.isBefore(validFrom)) throw new IllegalArgumentException("validUntil precedes validFrom");
        if (validUntil != null && validUntil.isBefore(observedAt)) throw new IllegalArgumentException("validUntil precedes observedAt");
        if (evidenceSource == null || evidenceSource.isBlank()) throw new IllegalArgumentException("evidenceSource must not be blank");
        if (provenance == null || provenance.isBlank()) throw new IllegalArgumentException("provenance must not be blank");
        Objects.requireNonNull(confidence, "confidence");
        if (trustedSourceReportedIdentity && (sourceReportedDeviceId == null || netScopeDeviceId == null)) {
            throw new IllegalArgumentException("trusted source identity requires source and NetScope device IDs");
        }
    }

    public boolean activeDuring(Instant from, Instant to) {
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(to, "to");
        return !validFrom.isAfter(from) && (validUntil == null || !validUntil.isBefore(to));
    }
}
