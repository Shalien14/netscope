package com.netscope.api;

import com.netscope.api.dto.DiagnosticEvidenceResponse;
import com.netscope.api.dto.DiagnosticFindingResponse;
import com.netscope.api.dto.DiagnosticReportResponse;
import com.netscope.api.dto.DnsHealthResponse;
import com.netscope.api.dto.HealthResponse;
import com.netscope.api.dto.LatencyResponse;
import com.netscope.api.dto.PacketLossResponse;
import com.netscope.monitoring.DiagnosticReport;
import com.netscope.monitoring.NetworkHealthAssessment;
import com.netscope.monitoring.NetworkHealthSnapshot;
import com.netscope.monitoring.StoredDiagnosticReport;
import com.netscope.monitoring.StoredNetworkHealthSnapshot;

final class ApiResponseMapper {
    private ApiResponseMapper() {}

    static HealthResponse health(StoredNetworkHealthSnapshot stored) {
        return health(stored.id(), stored.snapshot(), stored.assessment());
    }

    static HealthResponse health(NetworkHealthSnapshot snapshot, NetworkHealthAssessment assessment) {
        return health(null, snapshot, assessment);
    }

    private static HealthResponse health(Long id, NetworkHealthSnapshot snapshot,
                                         NetworkHealthAssessment assessment) {
        DnsHealthResponse dns = snapshot.dnsMeasurement().map(value -> new DnsHealthResponse(
                value.status(), value.totalQueries(), value.successfulQueries(), value.failedQueries(),
                value.failedHostnames(), value.resolutionLatency().map(ApiResponseMapper::latency).orElse(null),
                value.measuredAt())).orElse(null);
        return new HealthResponse(id, snapshot.measuredAt(), assessment.status(),
                snapshot.gatewayStatus(), snapshot.internetStatus(), snapshot.dnsStatus(), dns,
                snapshot.gatewayLatency().map(ApiResponseMapper::latency).orElse(null),
                snapshot.internetLatency().map(ApiResponseMapper::latency).orElse(null),
                snapshot.dnsLatency().map(ApiResponseMapper::latency).orElse(null),
                snapshot.gatewayPacketLoss().map(ApiResponseMapper::packetLoss).orElse(null),
                snapshot.internetPacketLoss().map(ApiResponseMapper::packetLoss).orElse(null),
                snapshot.networkQuality().quality(), snapshot.networkQuality().findings(),
                assessment.summary(), assessment.conditions(), assessment.contributingMeasurements(),
                assessment.assessedAt());
    }

    static DiagnosticReportResponse diagnostic(StoredDiagnosticReport stored) {
        return diagnostic(stored.id(), stored.report());
    }

    private static DiagnosticReportResponse diagnostic(long id, DiagnosticReport report) {
        return new DiagnosticReportResponse(id, report.generatedAt(), report.summary(),
                report.findings().size(), report.findings().stream().map(finding ->
                new DiagnosticFindingResponse(finding.id(), finding.category(), finding.severity(),
                        finding.confidence(), finding.title(), finding.explanation(),
                        finding.supportingEvidence().stream().map(evidence ->
                                new DiagnosticEvidenceResponse(evidence.source(), evidence.observation(),
                                        evidence.observedAt().orElse(null))).toList(),
                        finding.recommendedNextAction(), finding.detectedAt())).toList());
    }

    private static LatencyResponse latency(com.netscope.monitoring.LatencyMeasurement value) {
        return new LatencyResponse(value.target(), value.minimumMillis(), value.averageMillis(),
                value.maximumMillis(), value.sampleCount(), value.measuredAt());
    }

    private static PacketLossResponse packetLoss(com.netscope.monitoring.PacketLossMeasurement value) {
        return new PacketLossResponse(value.target(), value.totalProbes(), value.successfulProbes(),
                value.failedProbes(), value.lossPercentage(), value.measuredAt());
    }
}
