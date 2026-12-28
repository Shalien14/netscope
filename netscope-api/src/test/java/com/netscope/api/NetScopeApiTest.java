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
import com.netscope.monitoring.DeviceMonitoringSnapshot;
import com.netscope.monitoring.DeviceMonitoringStatus;
import com.netscope.monitoring.DeviceStatus;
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

import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.reset;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
}
