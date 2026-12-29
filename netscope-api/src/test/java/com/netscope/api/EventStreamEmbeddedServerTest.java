package com.netscope.api;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.netscope.core.model.Device;
import com.netscope.core.model.DeviceRecord;
import com.netscope.core.model.GatewayInfo;
import com.netscope.core.model.HostProbeResult;
import com.netscope.core.model.LocalSubnet;
import com.netscope.core.model.NetworkInterfaceInfo;
import com.netscope.collector.TrafficCollectorRuntime;
import com.netscope.discovery.InProcessNetScopeEventHub;
import com.netscope.discovery.NetScopeRuntime;
import com.netscope.monitoring.DeviceMonitoringSnapshot;
import com.netscope.monitoring.DeviceStatus;
import com.netscope.monitoring.DeviceStatusChangedEvent;
import com.netscope.monitoring.DiagnosticHistoryRepository;
import com.netscope.monitoring.NetworkHealthHistoryRepository;
import com.netscope.monitoring.NetworkHealthReport;
import com.netscope.monitoring.SentinelReportPublishedEvent;
import com.netscope.monitoring.StoredDiagnosticReport;
import com.netscope.traffic.TrafficAccountingConfiguration;
import com.netscope.traffic.TrafficBindingService;
import com.netscope.traffic.TrafficQueryService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.web.context.WebServerApplicationContext;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.http.MediaType;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

@Timeout(25)
class EventStreamEmbeddedServerTest {
    private static final Instant OCCURRED_AT = Instant.parse("2026-01-01T12:00:00Z");
    private static final UUID DEVICE_ID =
            UUID.fromString("00000000-0000-0000-0000-000000000030");

    private ConfigurableApplicationContext context;
    private InProcessNetScopeEventHub hub;
    private TestRuntime runtime;
    private SseEventStreamService streamService;
    private ObjectMapper objectMapper;
    private int port;
    private final HttpClient client = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .connectTimeout(Duration.ofSeconds(3))
            .build();

    @AfterEach
    void stopContext() {
        if (context != null && context.isActive()) {
            context.close();
        }
        context = null;
    }

    @Test
    void streamsNamedEventsWithIdsVersionedEnvelopesAndSseHeaders() throws Exception {
        startContext();
        HttpResponse<InputStream> response = openStream();
        assertEquals(200, response.statusCode());
        assertTrue(header(response, "Content-Type").contains(MediaType.TEXT_EVENT_STREAM_VALUE));
        assertEquals("no-cache", header(response, "Cache-Control"));
        assertEquals("no", header(response, "X-Accel-Buffering"));
        try (BufferedReader reader = reader(response)) {
            WireFrame connected = nextNonEmptyFrame(reader);
            assertEquals("connected", connected.comment());

            hub.publish(new DeviceStatusChangedEvent(
                    UUID.randomUUID(), OCCURRED_AT, DEVICE_ID, DeviceStatus.ONLINE,
                    DeviceStatus.SUSPECTED_OFFLINE, 1, OCCURRED_AT.plusSeconds(1)));
            hub.publish(new SentinelReportPublishedEvent(
                    UUID.randomUUID(), OCCURRED_AT.plusSeconds(2), 42L, 3));

            WireFrame deviceFrame = nextEventFrame(reader);
            assertEquals("1", deviceFrame.id());
            assertEquals("device.status.changed", deviceFrame.eventName());
            JsonNode deviceEnvelope = objectMapper.readTree(deviceFrame.data());
            assertEquals(1, deviceEnvelope.get("version").asInt());
            assertEquals("device.status.changed", deviceEnvelope.get("type").asText());
            assertEquals(1L, deviceEnvelope.get("sequence").asLong());
            assertEquals(DEVICE_ID.toString(), deviceEnvelope.get("payload").get("deviceId").asText());
            assertEquals("ONLINE", deviceEnvelope.get("payload").get("previousStatus").asText());
            assertEquals("SUSPECTED_OFFLINE",
                    deviceEnvelope.get("payload").get("currentStatus").asText());

            WireFrame sentinelFrame = nextEventFrame(reader);
            assertEquals("2", sentinelFrame.id());
            assertEquals("sentinel.report.published", sentinelFrame.eventName());
            JsonNode sentinelEnvelope = objectMapper.readTree(sentinelFrame.data());
            assertEquals(2L, sentinelEnvelope.get("sequence").asLong());
            assertEquals(42L, sentinelEnvelope.get("payload").get("reportId").asLong());
            assertEquals(3, sentinelEnvelope.get("payload").get("findingCount").asInt());
        }
    }

    @Test
    void replaysAfterLastEventIdAndResyncsWhenCursorIsUnavailable() throws Exception {
        startContext();
        for (int i = 1; i <= 5; i++) {
            hub.publish(deviceEvent(i));
        }

        try (BufferedReader replayReader = reader(openStream("Last-Event-ID", "2"))) {
            assertEquals("connected", nextNonEmptyFrame(replayReader).comment());
            assertEquals("3", nextEventFrame(replayReader).id());
            assertEquals("4", nextEventFrame(replayReader).id());
            assertEquals("5", nextEventFrame(replayReader).id());

            hub.publish(deviceEvent(6));
            WireFrame live = nextEventFrame(replayReader);
            assertEquals("6", live.id());
            assertEquals("device.status.changed", live.eventName());
        }

        try (BufferedReader resyncReader = reader(openStream("Last-Event-ID", "1"))) {
            assertEquals("connected", nextNonEmptyFrame(resyncReader).comment());
            WireFrame resync = nextNonEmptyFrame(resyncReader);
            assertEquals("6", resync.id());
            assertEquals("resync.required", resync.eventName());
            JsonNode envelope = objectMapper.readTree(resync.data());
            assertEquals(1, envelope.get("version").asInt());
            assertEquals("resync.required", envelope.get("type").asText());
            JsonNode payload = envelope.get("payload");
            assertEquals("REPLAY_UNAVAILABLE", payload.get("reason").asText());
            assertEquals(1L, payload.get("requestedLastEventId").asLong());
            assertEquals(4L, payload.get("oldestRetainedSequence").asLong());
            assertEquals(6L, payload.get("latestSequence").asLong());

            hub.publish(deviceEvent(7));
            WireFrame live = nextEventFrame(resyncReader);
            assertEquals("7", live.id());
            assertEquals(7L, objectMapper.readTree(live.data()).get("sequence").asLong());
        }
    }

    @Test
    void sendsHeartbeatsAndCleansUpAfterClientDisconnect() throws Exception {
        startContext();
        HttpResponse<InputStream> response = openStream();
        BufferedReader reader = reader(response);
        assertEquals("connected", nextNonEmptyFrame(reader).comment());

        int heartbeats = 0;
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(3);
        while (heartbeats < 2 && System.nanoTime() < deadline) {
            WireFrame frame = nextNonEmptyFrame(reader);
            assertNotNull(frame, "stream ended before heartbeats arrived");
            assertNull(frame.id());
            assertNull(frame.eventName());
            if ("heartbeat".equals(frame.comment())) {
                heartbeats++;
            }
        }
        assertTrue(heartbeats >= 2, "expected periodic heartbeat comments");
        assertEquals(1, streamService.activeConnectionCount());

        reader.close();
        response.body().close();
        awaitTrue(() -> streamService.activeConnectionCount() == 0);

        hub.publish(deviceEvent(1));
        try (BufferedReader nextReader = reader(openStream("Last-Event-ID", "1"))) {
            assertEquals("connected", nextNonEmptyFrame(nextReader).comment());
            hub.publish(deviceEvent(2));
            assertEquals("2", nextEventFrame(nextReader).id());
        }
    }

    @Test
    void containerAsyncTimeoutClosesIdleConnectionAndCleansUp() throws Exception {
        startContext("--netscope.api.sse.timeout-millis=250");
        long started = System.nanoTime();
        HttpResponse<InputStream> response = openStream();
        try (BufferedReader reader = reader(response)) {
            assertEquals("connected", nextNonEmptyFrame(reader).comment());
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
            while (reader.readLine() != null) {
                assertTrue(System.nanoTime() < deadline, "timed-out stream was not closed");
            }
        }
        long elapsedMillis = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - started);
        assertTrue(elapsedMillis >= 200, "stream ended before the configured timeout: " + elapsedMillis);
        awaitTrue(() -> streamService.activeConnectionCount() == 0);
    }

    @Test
    void serverShutdownClosesActiveStreamsAndClosesRuntimeHub() throws Exception {
        startContext();
        HttpResponse<InputStream> response = openStream();
        BufferedReader reader = reader(response);
        assertEquals("connected", nextNonEmptyFrame(reader).comment());
        hub.publish(deviceEvent(1));
        assertEquals("1", nextEventFrame(reader).id());

        context.close();
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        boolean closed = false;
        try {
            while (System.nanoTime() < deadline) {
                String line = reader.readLine();
                if (line == null) {
                    closed = true;
                    break;
                }
            }
        } catch (IOException expected) {
            closed = true;
        }
        assertTrue(closed, "active SSE stream was not closed when the server shut down");
        assertTrue(runtime.closed);
        assertFalse(runtime.closedWhileStreamsActive,
                "SSE service must be destroyed before its runtime/hub dependency");
        assertThrows(IllegalStateException.class, () -> hub.publish(deviceEvent(2)));
        assertEquals(0, streamService.activeConnectionCount());
        reader.close();
    }

    private void startContext(String... extraArgs) {
        hub = new InProcessNetScopeEventHub(3, 16);
        runtime = new TestRuntime(hub);
        java.util.Map<String, String> overrides = new java.util.LinkedHashMap<>();
        for (String arg : extraArgs) {
            overrides.put(arg.substring(0, arg.indexOf('=') + 1), arg);
        }
        List<String> args = new ArrayList<>();
        for (String defaultArg : List.of(
                "--server.port=0",
                "--server.address=127.0.0.1",
                "--spring.main.banner-mode=off",
                "--netscope.api.openapi.enabled=false",
                "--spring.mvc.throw-exception-if-no-handler-found=true",
                "--spring.web.resources.add-mappings=false",
                "--netscope.api.sse.heartbeat-interval-millis=40",
                "--netscope.api.sse.timeout-millis=5000",
                "--netscope.api.sse.delivery-threads=2",
                "--netscope.api.sse.delivery-queue-capacity=16",
                "--netscope.api.sse.connection-queue-capacity=16")) {
            String key = defaultArg.substring(0, defaultArg.indexOf('=') + 1);
            if (!overrides.containsKey(key)) {
                args.add(defaultArg);
            }
        }
        args.addAll(overrides.values());
        context = new SpringApplicationBuilder(NetScopeApiApplication.class)
                .web(WebApplicationType.SERVLET)
                .initializers((ApplicationContextInitializer<ConfigurableApplicationContext>) ctx -> {
                    if (!(ctx instanceof org.springframework.context.support.GenericApplicationContext generic)) {
                        throw new IllegalStateException("Expected a generic application context");
                    }
                    generic.registerBean("testNetScopeRuntime", NetScopeRuntime.class,
                            () -> runtime,
                            definition -> definition.setDestroyMethodName("close"));
                })
                .run(args.toArray(String[]::new));
        assertSame(runtime, context.getBean(NetScopeRuntime.class));
        assertEquals(1, context.getBeanNamesForType(NetScopeRuntime.class).length);
        port = ((WebServerApplicationContext) context).getWebServer().getPort();
        streamService = context.getBean(SseEventStreamService.class);
        runtime.streamService = streamService;
        objectMapper = context.getBean(ObjectMapper.class);
    }

    private HttpResponse<InputStream> openStream(String... headers) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(
                        URI.create("http://127.0.0.1:" + port + "/api/v1/events"))
                .header("Accept", MediaType.TEXT_EVENT_STREAM_VALUE)
                .GET();
        for (int i = 0; i < headers.length; i += 2) {
            builder.header(headers[i], headers[i + 1]);
        }
        return client.send(builder.build(), HttpResponse.BodyHandlers.ofInputStream());
    }

    private static String header(HttpResponse<?> response, String name) {
        return response.headers().firstValue(name).orElse("");
    }

    private static BufferedReader reader(HttpResponse<InputStream> response) {
        return new BufferedReader(new InputStreamReader(response.body(), StandardCharsets.UTF_8));
    }

    private static WireFrame nextNonEmptyFrame(BufferedReader reader) throws IOException {
        while (true) {
            WireFrame frame = readFrame(reader);
            if (frame == null || frame.hasContent()) {
                return frame;
            }
        }
    }

    private static WireFrame nextEventFrame(BufferedReader reader) throws IOException {
        while (true) {
            WireFrame frame = readFrame(reader);
            assertNotNull(frame, "stream ended while waiting for an event frame");
            if (frame.eventName() != null || frame.data() != null) {
                return frame;
            }
        }
    }

    private static WireFrame readFrame(BufferedReader reader) throws IOException {
        String id = null;
        String eventName = null;
        String comment = null;
        StringBuilder data = null;
        while (true) {
            String line = reader.readLine();
            if (line == null) {
                return null;
            }
            if (line.isEmpty()) {
                if (id != null || eventName != null || comment != null || data != null) {
                    return new WireFrame(id, eventName, comment,
                            data == null ? null : data.toString());
                }
                continue;
            }
            if (line.startsWith(":")) {
                comment = line.substring(1);
            } else if (line.startsWith("id:")) {
                id = line.substring("id:".length());
            } else if (line.startsWith("event:")) {
                eventName = line.substring("event:".length());
            } else if (line.startsWith("data:")) {
                if (data == null) {
                    data = new StringBuilder();
                } else {
                    data.append('\n');
                }
                data.append(line.substring("data:".length()));
            }
        }
    }

    private static DeviceStatusChangedEvent deviceEvent(int index) {
        return new DeviceStatusChangedEvent(
                UUID.randomUUID(), OCCURRED_AT.plusSeconds(index), DEVICE_ID,
                DeviceStatus.ONLINE, DeviceStatus.SUSPECTED_OFFLINE, 1,
                OCCURRED_AT.plusSeconds(index));
    }

    private static void awaitTrue(java.util.function.BooleanSupplier condition) throws Exception {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(4);
        while (System.nanoTime() < deadline) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(10);
        }
        assertTrue(condition.getAsBoolean(), "condition was not met in time");
    }

    private record WireFrame(String id, String eventName, String comment, String data) {
        private boolean hasContent() {
            return id != null || eventName != null || comment != null || data != null;
        }
    }

    private static final class TestRuntime implements NetScopeRuntime {
        private final InProcessNetScopeEventHub hub;
        private volatile boolean closed;
        private volatile boolean closedWhileStreamsActive;
        private volatile SseEventStreamService streamService;

        private TestRuntime(InProcessNetScopeEventHub hub) {
            this.hub = hub;
        }

        @Override
        public InProcessNetScopeEventHub eventHub() {
            return hub;
        }

        @Override
        public void close() {
            closedWhileStreamsActive =
                    streamService != null && streamService.activeConnectionCount() > 0;
            closed = true;
            hub.close();
        }

        @Override public Instant startedAt() { return Instant.now(); }
        @Override public List<NetworkInterfaceInfo> networkInterfaces() { return List.of(); }
        @Override public Optional<GatewayInfo> gateway() { return Optional.empty(); }
        @Override public Optional<LocalSubnet> subnet() { return Optional.empty(); }
        @Override public List<Device> arpDevices() { return List.of(); }
        @Override public List<HostProbeResult> responsiveHosts() { return List.of(); }
        @Override public List<DeviceRecord> devices() { return List.of(); }
        @Override public List<DeviceMonitoringSnapshot> monitoringSnapshot() { return List.of(); }
        @Override public Optional<NetworkHealthReport> initialHealthReport() { return Optional.empty(); }
        @Override public OptionalLong initialHealthSnapshotId() { return OptionalLong.empty(); }
        @Override public NetworkHealthHistoryRepository healthHistoryRepository() {
            throw new UnsupportedOperationException("Not used in this test");
        }
        @Override public DiagnosticHistoryRepository diagnosticHistoryRepository() {
            throw new UnsupportedOperationException("Not used in this test");
        }
        @Override public Optional<StoredDiagnosticReport> previousDiagnosticReport() {
            return Optional.empty();
        }
        @Override public boolean sentinelEnabled() { return true; }
        @Override public long monitoringIntervalSeconds() { return 30L; }
        @Override public TrafficQueryService trafficQueryService() {
            throw new UnsupportedOperationException("Not used in this test");
        }
        @Override public com.netscope.traffic.TrafficCoverageAssessment trafficCoverageAssessment() {
            throw new UnsupportedOperationException("Not used in this test");
        }
        @Override public TrafficBindingService trafficBindingService() {
            throw new UnsupportedOperationException("Not used in this test");
        }
        @Override public TrafficAccountingConfiguration trafficAccountingConfiguration() {
            throw new UnsupportedOperationException("Not used in this test");
        }
        @Override public TrafficCollectorRuntime trafficCollector() { return null; }
    }
}
