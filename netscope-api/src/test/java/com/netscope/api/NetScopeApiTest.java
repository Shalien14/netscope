package com.netscope.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.netscope.api.dto.DeviceResponse;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.DiscoverySource;
import com.netscope.core.model.GatewayInfo;
import com.netscope.core.model.LocalSubnet;
import com.netscope.core.model.NetworkInterfaceInfo;
import com.netscope.discovery.NetScopeRuntime;
import com.netscope.discovery.NetScopeRuntimeStatus;
import com.netscope.monitoring.DiagnosticCategory;
import com.netscope.monitoring.DiagnosticConfidence;
import com.netscope.monitoring.DiagnosticEvidence;
import com.netscope.monitoring.DiagnosticFinding;
import com.netscope.monitoring.DiagnosticHistoryRepository;
import com.netscope.monitoring.DiagnosticReport;
import com.netscope.monitoring.DiagnosticSeverity;
import com.netscope.monitoring.DnsHealthMeasurement;
import com.netscope.monitoring.DeviceMonitoringSnapshot;
import com.netscope.monitoring.DeviceMonitoringStatus;
import com.netscope.monitoring.DeviceStatus;
import com.netscope.monitoring.HealthStatus;
import com.netscope.monitoring.LatencyMeasurement;
import com.netscope.monitoring.NetworkHealthAssessment;
import com.netscope.monitoring.NetworkHealthHistoryRepository;
import com.netscope.monitoring.NetworkHealthSnapshot;
import com.netscope.monitoring.NetworkQuality;
import com.netscope.monitoring.NetworkQualityAssessment;
import com.netscope.monitoring.PacketLossMeasurement;
import com.netscope.monitoring.StoredDiagnosticReport;
import com.netscope.monitoring.StoredNetworkHealthSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.OptionalLong;

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.mock;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.mvc.throw-exception-if-no-handler-found=true",
        "spring.web.resources.add-mappings=false"
})
@AutoConfigureMockMvc
class NetScopeApiTest {
    private static final Instant STARTED = Instant.parse("2026-12-01T10:15:30Z");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper objectMapper;
    @Autowired ApplicationContext applicationContext;
    @MockitoBean NetScopeRuntime runtime;

    @BeforeEach
    void setUp() {
        reset(runtime);
        when(runtime.startedAt()).thenReturn(STARTED);
        when(runtime.networkInterfaces()).thenReturn(List.of());
        when(runtime.gateway()).thenReturn(Optional.empty());
        when(runtime.subnet()).thenReturn(Optional.empty());
        when(runtime.devices()).thenReturn(List.of());
        when(runtime.monitoringSnapshot()).thenReturn(List.of());
        when(runtime.managementStatus()).thenReturn(new NetScopeRuntimeStatus(
                NetScopeRuntimeStatus.State.RUNNING, STARTED, STARTED, true,
                "NetScope runtime is operational."));
    }

    @Test
    void springContextStartsWithOneRuntimeOwnerAndNoSeparateMonitoringServiceBean() {
        org.junit.jupiter.api.Assertions.assertEquals(1,
                applicationContext.getBeansOfType(NetScopeRuntime.class).size());
        org.junit.jupiter.api.Assertions.assertEquals(0,
                applicationContext.getBeansOfType(com.netscope.monitoring.NetworkMonitoringService.class).size());
    }

    @Test
    void systemEndpointReturnsApplicationStateAndIsoTimestamps() throws Exception {
        mvc.perform(get("/api/v1/system"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.applicationName").value("NetScope"))
                .andExpect(jsonPath("$.apiStatus").value("UP"))
                .andExpect(jsonPath("$.startedAt").value("2026-12-01T10:15:30Z"))
                .andExpect(jsonPath("$.serverTime").exists());
    }

    @Test
    void systemEndpointReflectsRuntimeLifecycleState() throws Exception {
        for (var testCase : List.of(
                new Object[]{NetScopeRuntimeStatus.State.RUNNING, "UP"},
                new Object[]{NetScopeRuntimeStatus.State.RESTARTING, "OUT_OF_SERVICE"},
                new Object[]{NetScopeRuntimeStatus.State.RESETTING, "OUT_OF_SERVICE"},
                new Object[]{NetScopeRuntimeStatus.State.STOPPED, "DOWN"},
                new Object[]{NetScopeRuntimeStatus.State.ERROR, "DOWN"})) {
            var state = (NetScopeRuntimeStatus.State) testCase[0];
            var expected = (String) testCase[1];
            when(runtime.managementStatus()).thenReturn(
                    new NetScopeRuntimeStatus(state, STARTED, STARTED, false, "Test"));

            mvc.perform(get("/api/v1/system"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.apiStatus").value(expected));
        }
    }

    @Test
    void managementEndpointsExposeSafeStatusAndDelegateLifecycleOperations() throws Exception {
        NetScopeRuntimeStatus status = new NetScopeRuntimeStatus(
                NetScopeRuntimeStatus.State.RUNNING, STARTED, STARTED, true,
                "NetScope runtime is operational.");
        when(runtime.managementStatus()).thenReturn(status);
        when(runtime.restart()).thenReturn(status);
        when(runtime.resetAllData("RESET")).thenReturn(status);

        mvc.perform(get("/api/v1/system/management/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RUNNING"))
                .andExpect(jsonPath("$.backendStatus").value("RUNNING"))
                .andExpect(jsonPath("$.collectorStatus").value("RUNNING"))
                .andExpect(jsonPath("$.lastSuccessfulStartupAt").value("2026-12-01T10:15:30Z"));
        mvc.perform(post("/api/v1/system/management/restart"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RUNNING"));
        mvc.perform(post("/api/v1/system/management/reset")
                        .contentType(org.springframework.http.MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(new com.netscope.api.dto.SystemResetRequest("RESET"))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RUNNING"));
        org.mockito.Mockito.verify(runtime).resetAllData("RESET");
    }

    @Test
    void resettingStatusPreservesResettingBackendAndCollectorStates() throws Exception {
        when(runtime.managementStatus()).thenReturn(new NetScopeRuntimeStatus(
                NetScopeRuntimeStatus.State.RESETTING, STARTED, STARTED, false,
                "Persistent NetScope data is being reset."));

        mvc.perform(get("/api/v1/system/management/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.state").value("RESETTING"))
                .andExpect(jsonPath("$.backendStatus").value("RESETTING"))
                .andExpect(jsonPath("$.collectorStatus").value("RESTARTING"));
    }

    @Test
    void interfaceEndpointMapsFieldsAndOmitsUnavailableMac() throws Exception {
        given(runtime.networkInterfaces()).willReturn(List.of(new NetworkInterfaceInfo(
                "en0", "Wi-Fi", "Unavailable", "192.168.1.20", true, false)));

        mvc.perform(get("/api/v1/network/interfaces"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("en0"))
                .andExpect(jsonPath("$[0].displayName").value("Wi-Fi"))
                .andExpect(jsonPath("$[0].ipAddress").value("192.168.1.20"))
                .andExpect(jsonPath("$[0].status").value("UP"))
                .andExpect(jsonPath("$[0].loopback").value(false))
                .andExpect(jsonPath("$[0].macAddress").doesNotExist());
    }

    @Test
    void gatewayEndpointReturnsAvailableGatewayAndHandlesMissingGateway() throws Exception {
        mvc.perform(get("/api/v1/network/gateway"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false))
                .andExpect(jsonPath("$.ipAddress").doesNotExist());

        given(runtime.gateway()).willReturn(Optional.of(new GatewayInfo("192.168.1.1", "en0")));
        mvc.perform(get("/api/v1/network/gateway"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(true))
                .andExpect(jsonPath("$.ipAddress").value("192.168.1.1"))
                .andExpect(jsonPath("$.interfaceName").value("en0"));
    }

    @Test
    void subnetEndpointReturnsCachedSubnetOrUnavailableShape() throws Exception {
        mvc.perform(get("/api/v1/network/subnet"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.available").value(false));

        given(runtime.subnet()).willReturn(Optional.of(new LocalSubnet(
                "en0", "192.168.1.20", 24, "192.168.1.0", "192.168.1.255")));
        mvc.perform(get("/api/v1/network/subnet"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.interfaceName").value("en0"))
                .andExpect(jsonPath("$.localIpAddress").value("192.168.1.20"))
                .andExpect(jsonPath("$.networkAddress").value("192.168.1.0"))
                .andExpect(jsonPath("$.broadcastAddress").value("192.168.1.255"))
                .andExpect(jsonPath("$.prefixLength").value(24));
    }

    @Test
    void deviceEndpointJoinsBulkMonitoringSnapshotAndReturnsSortedImmutableValues() throws Exception {
        UUID id = UUID.fromString("92029010-8ba6-44f0-8a89-b3228d10bad0");
        Instant seen = Instant.parse("2026-12-01T10:00:00Z");
        Instant evaluated = Instant.parse("2026-12-01T10:20:00Z");
        DeviceRecord device = new DeviceRecord(id, "AA:BB:CC:DD:EE:FF", "sensor", "en0",
                Set.of("192.0.2.20", "192.0.2.10"), Set.of(DiscoverySource.ARP_CACHE,
                DiscoverySource.ACTIVE_PROBE), seen, seen.plusSeconds(5));
        DeviceMonitoringSnapshot monitoring = new DeviceMonitoringSnapshot(id, Optional.of("sensor"),
                device.ipAddresses(), new DeviceMonitoringStatus(DeviceStatus.ONLINE, 0),
                Optional.of(evaluated), Optional.of(evaluated));
        given(runtime.devices()).willReturn(List.of(device));
        given(runtime.monitoringSnapshot()).willReturn(List.of(monitoring));

        mvc.perform(get("/api/v1/devices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id.toString()))
                .andExpect(jsonPath("$[0].ipAddresses[0]").value("192.0.2.10"))
                .andExpect(jsonPath("$[0].macAddress").value("AA:BB:CC:DD:EE:FF"))
                .andExpect(jsonPath("$[0].discoverySources[0]").value("ACTIVE_PROBE"))
                .andExpect(jsonPath("$[0].firstSeen").value("2026-12-01T10:00:00Z"))
                .andExpect(jsonPath("$[0].monitoringStatus").value("ONLINE"))
                .andExpect(jsonPath("$[0].lastMonitoringEvaluationTime")
                        .value("2026-12-01T10:20:00Z"));
    }

    @Test
    void emptyDeviceListReturnsOkArrayAndMissingMonitoringStateIsUnknown() throws Exception {
        mvc.perform(get("/api/v1/devices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", org.hamcrest.Matchers.hasSize(0)));

        UUID id = UUID.randomUUID();
        DeviceRecord device = new DeviceRecord(id, null, null, "Unknown", Set.of(), Set.of(),
                STARTED, STARTED);
        given(runtime.devices()).willReturn(List.of(device));
        mvc.perform(get("/api/v1/devices"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].monitoringStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$[0].macAddress").doesNotExist())
                .andExpect(jsonPath("$[0].hostname").doesNotExist())
                .andExpect(jsonPath("$[0].lastMonitoringEvaluationTime").doesNotExist());
    }

    @Test
    void errorsUseSafeConsistentJsonAndCorrectStatusCodes() throws Exception {
        mvc.perform(put("/api/v1/system"))
                .andExpect(status().isMethodNotAllowed())
                .andExpect(jsonPath("$.code").value("METHOD_NOT_ALLOWED"))
                .andExpect(jsonPath("$.timestamp").exists());

        mvc.perform(get("/api/v1/missing"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));

        when(runtime.devices()).thenThrow(new IllegalStateException("private database details"));
        mvc.perform(get("/api/v1/devices"))
                .andExpect(status().isInternalServerError())
                .andExpect(jsonPath("$.code").value("INTERNAL_ERROR"))
                .andExpect(jsonPath("$.message").value("An unexpected error occurred."));
    }

    @Test
    void dtoSerializationUsesIso8601StringsAndDoesNotExposeNullOptionals() throws Exception {
        JsonNode json = objectMapper.readTree(objectMapper.writeValueAsBytes(
                new DeviceResponse(UUID.randomUUID(), List.of(), null, null, null, List.of(),
                        STARTED, STARTED, DeviceStatus.UNKNOWN.name(), null)));

        org.junit.jupiter.api.Assertions.assertEquals("2026-12-01T10:15:30Z", json.get("firstSeen").asText());
        org.junit.jupiter.api.Assertions.assertFalse(json.has("macAddress"));
        org.junit.jupiter.api.Assertions.assertFalse(json.has("lastMonitoringEvaluationTime"));
    }

    @Test
    void latestHealthEndpointReturnsSnapshotAssessmentAndAllAvailableMeasurements() throws Exception {
        NetworkHealthHistoryRepository history = mock(NetworkHealthHistoryRepository.class);
        when(runtime.healthHistoryRepository()).thenReturn(history);
        Instant measuredAt = Instant.parse("2026-12-01T10:22:00Z");
        LatencyMeasurement latency = new LatencyMeasurement("gateway", 2, 3, 4, 2, measuredAt);
        PacketLossMeasurement loss = new PacketLossMeasurement("gateway", 4, 3, 1, 25, measuredAt);
        DnsHealthMeasurement dns = new DnsHealthMeasurement(HealthStatus.HEALTHY,
                2, 2, 0, List.of(), Optional.of(latency), measuredAt);
        NetworkHealthSnapshot snapshot = new NetworkHealthSnapshot(HealthStatus.HEALTHY,
                HealthStatus.DEGRADED, Optional.of(dns), Optional.of(latency), Optional.of(latency),
                Optional.of(loss), Optional.of(loss), new NetworkQualityAssessment(NetworkQuality.ELEVATED,
                List.of("internet latency elevated")), measuredAt);
        NetworkHealthAssessment assessment = new NetworkHealthAssessment(HealthStatus.DEGRADED,
                "External connectivity is impaired.", List.of("Internet probe was partial."),
                List.of("gateway probe", "internet probe"), measuredAt.plusSeconds(1));
        when(history.findLatest()).thenReturn(Optional.of(new StoredNetworkHealthSnapshot(7, snapshot, assessment)));

        mvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshotId").value(7))
                .andExpect(jsonPath("$.overallStatus").value("DEGRADED"))
                .andExpect(jsonPath("$.gatewayStatus").value("HEALTHY"))
                .andExpect(jsonPath("$.externalConnectivityStatus").value("DEGRADED"))
                .andExpect(jsonPath("$.dns.status").value("HEALTHY"))
                .andExpect(jsonPath("$.gatewayLatency.measuredAt").value("2026-12-01T10:22:00Z"))
                .andExpect(jsonPath("$.gatewayPacketLoss.lossPercentage").value(25.0))
                .andExpect(jsonPath("$.networkQuality").value("ELEVATED"))
                .andExpect(jsonPath("$.assessmentExplanation").value("External connectivity is impaired."))
                .andExpect(jsonPath("$.assessedAt").value("2026-12-01T10:22:01Z"));
    }

    @Test
    void healthEndpointFallsBackToInMemoryStartupReportAndDoesNotInventMeasurements() throws Exception {
        NetworkHealthHistoryRepository history = mock(NetworkHealthHistoryRepository.class);
        when(runtime.healthHistoryRepository()).thenReturn(history);
        when(history.findLatest()).thenReturn(Optional.empty());
        when(runtime.initialHealthReport()).thenReturn(Optional.of(new com.netscope.monitoring.NetworkHealthReport(
                new NetworkHealthSnapshot(HealthStatus.UNKNOWN, HealthStatus.UNKNOWN,
                        Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                        NetworkQualityAssessment.unknown(), STARTED),
                new NetworkHealthAssessment(HealthStatus.UNKNOWN, "Not enough evidence.", List.of(),
                        List.of(), STARTED))));

        mvc.perform(get("/api/v1/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.snapshotTimestamp").value("2026-12-01T10:15:30Z"))
                .andExpect(jsonPath("$.overallStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$.dnsStatus").value("UNKNOWN"))
                .andExpect(jsonPath("$.dns").doesNotExist())
                .andExpect(jsonPath("$.gatewayLatency").doesNotExist())
                .andExpect(jsonPath("$.externalPacketLoss").doesNotExist());
    }

    @Test
    void missingHealthDataReturnsConsistentNotFoundResponse() throws Exception {
        NetworkHealthHistoryRepository history = mock(NetworkHealthHistoryRepository.class);
        when(runtime.healthHistoryRepository()).thenReturn(history);
        when(history.findLatest()).thenReturn(Optional.empty());
        when(runtime.initialHealthReport()).thenReturn(Optional.empty());

        mvc.perform(get("/api/v1/health"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"))
                .andExpect(jsonPath("$.timestamp").exists());
    }

    @Test
    void healthHistoryIsBoundedAndSortedNewestFirst() throws Exception {
        NetworkHealthHistoryRepository history = mock(NetworkHealthHistoryRepository.class);
        when(runtime.healthHistoryRepository()).thenReturn(history);
        NetworkHealthSnapshot older = minimalHealth(STARTED);
        NetworkHealthSnapshot newer = minimalHealth(STARTED.plusSeconds(60));
        NetworkHealthAssessment olderAssessment = assessment(older.measuredAt());
        NetworkHealthAssessment newerAssessment = assessment(newer.measuredAt());
        when(history.findRecent(2)).thenReturn(List.of(
                new StoredNetworkHealthSnapshot(10, older, olderAssessment),
                new StoredNetworkHealthSnapshot(11, newer, newerAssessment)));

        mvc.perform(get("/api/v1/health/history").param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.count").value(2))
                .andExpect(jsonPath("$.snapshots[0].snapshotId").value(11))
                .andExpect(jsonPath("$.snapshots[1].snapshotId").value(10));
        mvc.perform(get("/api/v1/health/history").param("limit", "101"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void latestDiagnosticIncludesFindingsAndTimestampedEvidence() throws Exception {
        DiagnosticHistoryRepository history = mock(DiagnosticHistoryRepository.class);
        when(runtime.diagnosticHistoryRepository()).thenReturn(history);
        Instant at = STARTED.plusSeconds(30);
        DiagnosticFinding finding = finding("SNTL-DNS-01", at);
        DiagnosticReport report = new DiagnosticReport("DNS resolution is failing.", List.of(finding), at);
        when(history.findLatest()).thenReturn(Optional.of(new StoredDiagnosticReport(28, report)));

        mvc.perform(get("/api/v1/diagnostics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reportId").value(28))
                .andExpect(jsonPath("$.reportTimestamp").value("2026-12-01T10:16:00Z"))
                .andExpect(jsonPath("$.findingCount").value(1))
                .andExpect(jsonPath("$.findings[0].severity").value("WARNING"))
                .andExpect(jsonPath("$.findings[0].confidence").value("HIGH"))
                .andExpect(jsonPath("$.findings[0].category").value("DNS"))
                .andExpect(jsonPath("$.findings[0].supportingEvidence[0].observedAt")
                        .value("2026-12-01T10:16:00Z"))
                .andExpect(jsonPath("$.findings[0].recommendedNextAction").exists());
    }

    @Test
    void diagnosticsSupportsEmptyReportsHistoryAndReportLookup() throws Exception {
        DiagnosticHistoryRepository history = mock(DiagnosticHistoryRepository.class);
        when(runtime.diagnosticHistoryRepository()).thenReturn(history);
        StoredDiagnosticReport older = new StoredDiagnosticReport(2,
                new DiagnosticReport("No issue found.", List.of(), STARTED));
        StoredDiagnosticReport newer = new StoredDiagnosticReport(3,
                new DiagnosticReport("Insufficient evidence.", List.of(), STARTED.plusSeconds(1)));
        when(history.findLatest()).thenReturn(Optional.of(newer));
        when(history.findRecent(2)).thenReturn(List.of(older, newer));
        when(history.findById(2)).thenReturn(Optional.of(older));

        mvc.perform(get("/api/v1/diagnostics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.findingCount").value(0))
                .andExpect(jsonPath("$.findings").isEmpty());
        mvc.perform(get("/api/v1/diagnostics/history").param("limit", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reports[0].reportId").value(3))
                .andExpect(jsonPath("$.reports[1].reportId").value(2));
        mvc.perform(get("/api/v1/diagnostics/2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.reportId").value(2));
        mvc.perform(get("/api/v1/diagnostics/99"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value("NOT_FOUND"));
        mvc.perform(get("/api/v1/diagnostics/history").param("limit", "0"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("INVALID_REQUEST"));
    }

    @Test
    void openApiAndSwaggerUiAreAvailableByDefault() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.info.title").value("NetScope API"))
                .andExpect(jsonPath("$.paths['/api/v1/health']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/diagnostics/{id}']").exists())
                .andExpect(jsonPath("$.paths['/api/v1/health'].get.responses['500']").exists())
                .andExpect(jsonPath("$.components.schemas.ApiErrorResponse").exists());
        mvc.perform(get("/swagger-ui/index.html"))
                .andExpect(status().isOk());
    }

    private static NetworkHealthSnapshot minimalHealth(Instant at) {
        return new NetworkHealthSnapshot(HealthStatus.UNKNOWN, HealthStatus.UNKNOWN,
                Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(), Optional.empty(),
                NetworkQualityAssessment.unknown(), at);
    }

    private static NetworkHealthAssessment assessment(Instant at) {
        return new NetworkHealthAssessment(HealthStatus.UNKNOWN, "Unknown.", List.of(), List.of(), at);
    }

    private static DiagnosticFinding finding(String id, Instant at) {
        return new DiagnosticFinding(id, DiagnosticCategory.DNS, DiagnosticSeverity.WARNING,
                DiagnosticConfidence.HIGH, "DNS resolution issue", "Configured DNS checks failed.",
                List.of(new DiagnosticEvidence("DNS probe", "2 hostnames failed", at)),
                "Check the configured resolver.", at);
    }
}
